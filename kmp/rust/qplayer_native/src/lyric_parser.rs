// Single-pass byte parsers matching YrcParser.java and LrcParser.java.
// Encodes lines as:
// [lineCount: u32 BE]
//   per line: [vocalChannel: u8 (0=MAIN, 1=BACKGROUND)][sylCount: u32 BE]
//     per syllable: [startMs: i64 BE][durMs: i64 BE][textLen: u32 BE][text UTF-8]

struct Syllable<'a> {
    start_ms: i64,
    dur_ms: i64,
    text: String,
    _marker: std::marker::PhantomData<&'a str>,
}

struct Line<'a> {
    channel: u8,
    syllables: Vec<Syllable<'a>>,
}

impl<'a> Line<'a> {
    #[inline]
    fn start_ms(&self) -> i64 {
        self.syllables.first().map_or(0, |s| s.start_ms)
    }
}

pub fn parse_yrc(content: &str) -> Vec<u8> {
    let mut lines: Vec<Line> = Vec::new();
    for raw in content.split('\n') {
        let line = raw.strip_suffix('\r').unwrap_or(raw).trim_matches(|c: char| c <= ' ');
        if line.is_empty() {
            continue;
        }
        let Some((_l_start, _l_dur, mut pos)) = parse_yrc_header(line.as_bytes()) else {
            continue;
        };

        let mut main = Line {
            channel: 0,
            syllables: Vec::new(),
        };
        let mut bg = Line {
            channel: 1,
            syllables: Vec::new(),
        };
        let mut in_bg = false;
        let bytes = line.as_bytes();

        while let Some(open_rel) = memchr_byte(&bytes[pos..], b'(') {
            let abs = pos + open_rel;
            if let Some((start, dur, text_start)) = parse_yrc_tuple(bytes, abs) {
                let next_open = memchr_byte(&bytes[text_start..], b'(')
                    .map_or(bytes.len(), |r| text_start + r);
                let text = &line[text_start..next_open];
                let has_open = text.contains('（');
                let has_close = text.contains('）');
                let to_bg = in_bg || has_open;
                if has_open {
                    in_bg = true;
                }
                let stripped = if has_open || has_close {
                    text.replace('（', "").replace('）', "")
                } else {
                    text.to_string()
                };
                if !stripped.is_empty() {
                    let target = if to_bg { &mut bg } else { &mut main };
                    target.syllables.push(Syllable {
                        start_ms: start,
                        dur_ms: dur,
                        text: stripped,
                        _marker: std::marker::PhantomData,
                    });
                }
                if has_close {
                    in_bg = false;
                }
                pos = next_open;
            } else {
                pos = abs + 1;
            }
        }

        if !main.syllables.is_empty() {
            lines.push(main);
        }
        if !bg.syllables.is_empty() {
            lines.push(bg);
        }
    }

    lines.sort_by_key(|l| l.start_ms());
    encode_lines(&lines)
}

pub fn parse_lrc(content: &str) -> Vec<u8> {
    let mut lines: Vec<Line> = Vec::new();
    let mut stamps: Vec<i64> = Vec::with_capacity(4);

    for raw in content.split(|c| c == '\n' || c == '\r') {
        let line = trim_lrc_line(raw);
        if line.is_empty() {
            continue;
        }
        stamps.clear();
        let bytes = line.as_bytes();
        let mut last_end = 0usize;
        while let Some((ts, next_pos)) = parse_lrc_bracket_ts(bytes, last_end) {
            stamps.push(ts);
            last_end = next_pos;
        }
        if stamps.is_empty() {
            continue;
        }
        let body = &line[last_end..];
        for &start in &stamps {
            let mut ll = Line {
                channel: 0,
                syllables: Vec::new(),
            };
            if body.contains('<') {
                parse_enhanced_body(&mut ll, body, start);
            } else {
                ll.syllables.push(Syllable {
                    start_ms: start,
                    dur_ms: 0,
                    text: body.to_string(),
                    _marker: std::marker::PhantomData,
                });
            }
            lines.push(ll);
        }
    }

    lines.sort_by_key(|l| l.start_ms());

    // Post-pass gap fill matching LrcParser.java lines 76-89.
    let len = lines.len();
    for i in 0..len {
        let start = lines[i].start_ms();
        let next = if i + 1 < len {
            lines[i + 1].start_ms()
        } else {
            start + 5000
        };
        let gap = (next - start).clamp(500, 8000);
        for s in &mut lines[i].syllables {
            if s.dur_ms == 0 {
                s.dur_ms = gap;
            }
        }
    }

    encode_lines(&lines)
}

fn parse_enhanced_body(out: &mut Line, body: &str, line_start: i64) {
    let bytes = body.as_bytes();
    let mut cursor_ms = line_start;
    let mut cursor_idx = 0usize;
    let mut opened = false;
    let mut pending_text: Option<&str> = None;

    let mut search = 0usize;
    while let Some(rel) = memchr_byte(&bytes[search..], b'<') {
        let tag_start = search + rel;
        let Some((tag_ms, tag_end)) = parse_lrc_angle_ts(bytes, tag_start) else {
            search = tag_start + 1;
            continue;
        };
        let segment = &body[cursor_idx..tag_start];
        if opened {
            if let Some(pending) = pending_text {
                let dur = (tag_ms - cursor_ms).max(0);
                out.syllables.push(Syllable {
                    start_ms: cursor_ms,
                    dur_ms: dur,
                    text: pending.to_string(),
                    _marker: std::marker::PhantomData,
                });
            }
        } else if !segment.is_empty() {
            let dur = (tag_ms - cursor_ms).max(0);
            out.syllables.push(Syllable {
                start_ms: cursor_ms,
                dur_ms: dur,
                text: segment.to_string(),
                _marker: std::marker::PhantomData,
            });
        }
        cursor_ms = tag_ms;
        cursor_idx = tag_end;
        pending_text = None;
        opened = true;

        let run_end = memchr_byte(&bytes[cursor_idx..], b'<').map_or(body.len(), |r| cursor_idx + r);
        let run = &body[cursor_idx..run_end];
        if !run.is_empty() {
            pending_text = Some(run);
        }
        search = tag_end;
    }

    if opened {
        if let Some(pending) = pending_text {
            out.syllables.push(Syllable {
                start_ms: cursor_ms,
                dur_ms: 0,
                text: pending.to_string(),
                _marker: std::marker::PhantomData,
            });
        }
    }
    if out.syllables.is_empty() {
        out.syllables.push(Syllable {
            start_ms: line_start,
            dur_ms: 0,
            text: strip_angle_tags(body),
            _marker: std::marker::PhantomData,
        });
    }
}

fn strip_angle_tags(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    let mut in_tag = false;
    for ch in s.chars() {
        if ch == '<' {
            in_tag = true;
        } else if ch == '>' {
            in_tag = false;
        } else if !in_tag {
            out.push(ch);
        }
    }
    out
}

fn trim_lrc_line(s: &str) -> &str {
    let trimmed_start = s.trim_start_matches(|c: char| c == '\u{FEFF}' || c.is_whitespace());
    trimmed_start.trim_end_matches(|c: char| c.is_whitespace())
}

#[inline]
fn memchr_byte(haystack: &[u8], needle: u8) -> Option<usize> {
    haystack.iter().position(|&b| b == needle)
}

fn parse_digits(b: &[u8], mut p: usize) -> Option<(i64, usize, usize)> {
    let start = p;
    let mut val: i64 = 0;
    while p < b.len() && b[p].is_ascii_digit() {
        val = val.saturating_mul(10).saturating_add((b[p] - b'0') as i64);
        p += 1;
    }
    if p == start {
        None
    } else {
        Some((val, p - start, p))
    }
}

fn parse_yrc_header(b: &[u8]) -> Option<(i64, i64, usize)> {
    if b.first().copied() != Some(b'[') {
        return None;
    }
    let (start, _, p1) = parse_digits(b, 1)?;
    if b.get(p1).copied() != Some(b',') {
        return None;
    }
    let (dur, _, p2) = parse_digits(b, p1 + 1)?;
    if b.get(p2).copied() != Some(b']') {
        return None;
    }
    Some((start, dur, p2 + 1))
}

fn parse_yrc_tuple(b: &[u8], open_idx: usize) -> Option<(i64, i64, usize)> {
    if b.get(open_idx).copied() != Some(b'(') {
        return None;
    }
    let (start, _, p1) = parse_digits(b, open_idx + 1)?;
    if b.get(p1).copied() != Some(b',') {
        return None;
    }
    let (dur, _, p2) = parse_digits(b, p1 + 1)?;
    if b.get(p2).copied() != Some(b',') {
        return None;
    }
    let (_flag, _, p3) = parse_digits(b, p2 + 1)?;
    if b.get(p3).copied() != Some(b')') {
        return None;
    }
    Some((start, dur, p3 + 1))
}

#[inline]
fn parse_lrc_bracket_ts(b: &[u8], start: usize) -> Option<(i64, usize)> {
    parse_ts_delimited(b, start, b'[', b']')
}

#[inline]
fn parse_lrc_angle_ts(b: &[u8], start: usize) -> Option<(i64, usize)> {
    parse_ts_delimited(b, start, b'<', b'>')
}

fn parse_ts_delimited(b: &[u8], start: usize, open: u8, close: u8) -> Option<(i64, usize)> {
    if b.get(start).copied() != Some(open) {
        return None;
    }
    let (min, _, p1) = parse_digits(b, start + 1)?;
    if b.get(p1).copied() != Some(b':') {
        return None;
    }
    let (sec, _, mut p2) = parse_digits(b, p1 + 1)?;
    let mut frac_ms = 0i64;
    if matches!(b.get(p2).copied(), Some(b'.' | b':')) {
        let frac_start = p2 + 1;
        let (_, frac_len, p3) = parse_digits(b, frac_start)?;
        frac_ms = fraction_ms(&b[frac_start..frac_start + frac_len]);
        p2 = p3;
    }
    if b.get(p2).copied() != Some(close) {
        return None;
    }
    Some((min * 60_000 + sec * 1000 + frac_ms, p2 + 1))
}

#[inline]
fn fraction_ms(digits: &[u8]) -> i64 {
    let d0 = digits.first().copied().map_or(0, |c| (c - b'0') as i64);
    let d1 = digits.get(1).copied().map_or(0, |c| (c - b'0') as i64);
    let d2 = digits.get(2).copied().map_or(0, |c| (c - b'0') as i64);
    d0 * 100 + d1 * 10 + d2
}

fn encode_lines(lines: &[Line]) -> Vec<u8> {
    let mut total = 4usize;
    for l in lines {
        total += 5;
        for s in &l.syllables {
            total += 20 + s.text.len();
        }
    }
    let mut out = Vec::with_capacity(total);
    out.extend_from_slice(&(lines.len() as u32).to_be_bytes());
    for l in lines {
        out.push(l.channel);
        out.extend_from_slice(&(l.syllables.len() as u32).to_be_bytes());
        for s in &l.syllables {
            out.extend_from_slice(&s.start_ms.to_be_bytes());
            out.extend_from_slice(&s.dur_ms.to_be_bytes());
            let tb = s.text.as_bytes();
            out.extend_from_slice(&(tb.len() as u32).to_be_bytes());
            out.extend_from_slice(tb);
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn decode_first_line_summary(blob: &[u8]) -> (u32, u8, Vec<(i64, i64, String)>) {
        let count = u32::from_be_bytes(blob[0..4].try_into().unwrap());
        let ch = blob[4];
        let syl_n = u32::from_be_bytes(blob[5..9].try_into().unwrap()) as usize;
        let mut p = 9;
        let mut syls = Vec::with_capacity(syl_n);
        for _ in 0..syl_n {
            let st = i64::from_be_bytes(blob[p..p + 8].try_into().unwrap());
            let du = i64::from_be_bytes(blob[p + 8..p + 16].try_into().unwrap());
            let len = u32::from_be_bytes(blob[p + 16..p + 20].try_into().unwrap()) as usize;
            let text = String::from_utf8(blob[p + 20..p + 20 + len].to_vec()).unwrap();
            p += 20 + len;
            syls.push((st, du, text));
        }
        (count, ch, syls)
    }

    #[test]
    fn parses_yrc_with_background_parentheses() {
        let yrc = "[1000,2000](1000,500,0)Hi (1500,200,0)（(1500,300,0)bg(1800,100,0)）\n";
        let blob = parse_yrc(yrc);
        let (count, ch, syls) = decode_first_line_summary(&blob);
        assert_eq!(count, 2);
        assert_eq!(ch, 0);
        assert_eq!(syls, vec![(1000, 500, "Hi ".to_string())]);
    }

    #[test]
    fn parses_enhanced_lrc_and_fills_last_syllable_gap() {
        let lrc = "[00:10.0]<00:10.0>ab<00:10.5>cd\n[00:12.0]next";
        let blob = parse_lrc(lrc);
        let (count, _, syls) = decode_first_line_summary(&blob);
        assert_eq!(count, 2);
        assert_eq!(
            syls,
            vec![
                (10_000, 500, "ab".to_string()),
                (10_500, 2000, "cd".to_string()),
            ]
        );
    }
}
