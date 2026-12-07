/// Fast native substring track filter over packed length-prefixed UTF-8 entries:
/// `haystack`: `[count: u32 BE]` followed by `count` entries of `[len: u32 BE][utf8 bytes]`.
/// Returns matching 0-based indices (`i32`) matching `query` case-insensitively.
pub fn filter_packed_tracks(haystack: &[u8], query: &str) -> Vec<i32> {
    let q = query.trim();
    if haystack.len() < 4 {
        return Vec::new();
    }
    let count = u32::from_be_bytes([haystack[0], haystack[1], haystack[2], haystack[3]]) as usize;
    if q.is_empty() {
        return (0..count as i32).collect();
    }

    let q_bytes = q.as_bytes();
    let q_ascii_lower: Option<Vec<u8>> = if q.is_ascii() {
        Some(q_bytes.iter().map(|b| b.to_ascii_lowercase()).collect())
    } else {
        None
    };
    let q_unicode_lower: String = if q_ascii_lower.is_none() {
        q.to_lowercase()
    } else {
        String::new()
    };

    let mut out = Vec::new();
    let mut pos = 4usize;
    for idx in 0..count {
        if pos + 4 > haystack.len() {
            break;
        }
        let len = u32::from_be_bytes([
            haystack[pos],
            haystack[pos + 1],
            haystack[pos + 2],
            haystack[pos + 3],
        ]) as usize;
        pos += 4;
        if pos + len > haystack.len() {
            break;
        }
        let entry = &haystack[pos..pos + len];
        pos += len;

        let matched = if let Some(ref qa) = q_ascii_lower {
            contains_ascii_ignore_case(entry, qa)
        } else if let Ok(s) = std::str::from_utf8(entry) {
            if s.is_ascii() {
                false
            } else {
                s.to_lowercase().contains(&q_unicode_lower)
            }
        } else {
            false
        };
        if matched {
            out.push(idx as i32);
        }
    }
    out
}

#[inline]
fn contains_ascii_ignore_case(haystack: &[u8], lower_needle: &[u8]) -> bool {
    let n = lower_needle.len();
    if n == 0 {
        return true;
    }
    if haystack.len() < n {
        return false;
    }
    let first = lower_needle[0];
    let limit = haystack.len() - n;
    for i in 0..=limit {
        if haystack[i].to_ascii_lowercase() != first {
            continue;
        }
        let mut ok = true;
        for j in 1..n {
            if haystack[i + j].to_ascii_lowercase() != lower_needle[j] {
                ok = false;
                break;
            }
        }
        if ok {
            return true;
        }
    }
    false
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn filters_ascii_and_cjk_tracks_case_insensitively() {
        let items = [
            "Bohemian Rhapsody\0Queen\0A Night at the Opera",
            "稻香\0周杰伦\0魔杰座",
            "Skyfall\0Adele\0OST",
        ];
        let mut packed = Vec::new();
        packed.extend_from_slice(&(items.len() as u32).to_be_bytes());
        for s in items {
            let b = s.as_bytes();
            packed.extend_from_slice(&(b.len() as u32).to_be_bytes());
            packed.extend_from_slice(b);
        }
        assert_eq!(filter_packed_tracks(&packed, "QUEEN"), vec![0]);
        assert_eq!(filter_packed_tracks(&packed, "周杰伦"), vec![1]);
        assert_eq!(filter_packed_tracks(&packed, "sky"), vec![2]);
    }
}
