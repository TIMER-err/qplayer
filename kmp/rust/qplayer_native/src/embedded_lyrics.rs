use std::io::{Read, Seek, SeekFrom};

const MAX_HEAD: usize = 4 * 1024 * 1024;

#[cfg(unix)]
extern "C" {
    fn dup(oldfd: std::os::raw::c_int) -> std::os::raw::c_int;
}

/// Zero-copy extractor for MP3 ID3v2 USLT/ULT and FLAC VORBIS_COMMENT LYRICS/UNSYNCEDLYRICS,
/// matching `dev.t1m3.qplayer.library.EmbeddedLyrics`.
pub fn extract(head: &[u8]) -> Option<String> {
    if head.len() >= 10 && &head[..3] == b"ID3" {
        return from_id3(head);
    }
    if head.len() >= 4 && &head[..4] == b"fLaC" {
        return from_flac(head);
    }
    None
}

/// Seeking extractor over any readable+seekable stream: skips large APIC/PICTURE/PADDING frames
/// with a single seek instead of buffering up to 4 MB into Java/native memory.
pub fn extract_from_reader<R: Read + Seek>(r: &mut R) -> Option<String> {
    r.seek(SeekFrom::Start(0)).ok()?;
    let mut hdr = [0u8; 10];
    let n = read_up_to(r, &mut hdr)?;
    if n >= 10 && &hdr[..3] == b"ID3" {
        return from_id3_reader(r, &hdr);
    }
    if n >= 4 && &hdr[..4] == b"fLaC" {
        r.seek(SeekFrom::Start(4)).ok()?;
        return from_flac_reader(r);
    }
    None
}

/// Duplicates the caller-owned FD (without closing the original) and runs seeking extraction.
#[cfg(unix)]
pub fn extract_from_fd(fd: i32) -> Option<String> {
    use std::os::unix::io::FromRawFd;
    if fd < 0 {
        return None;
    }
    // `dup` preserves MediaStore/FUSE access without path re-open checks in SELinux.
    let dup_fd = unsafe { dup(fd) };
    if dup_fd < 0 {
        return None;
    }
    let mut file = unsafe { std::fs::File::from_raw_fd(dup_fd) };
    extract_from_reader(&mut file)
}

#[cfg(not(unix))]
pub fn extract_from_fd(_fd: i32) -> Option<String> {
    None
}

fn read_up_to<R: Read>(r: &mut R, buf: &mut [u8]) -> Option<usize> {
    let mut total = 0;
    while total < buf.len() {
        match r.read(&mut buf[total..]) {
            Ok(0) => break,
            Ok(n) => total += n,
            Err(_) => return if total > 0 { Some(total) } else { None },
        }
    }
    Some(total)
}

fn from_id3_reader<R: Read + Seek>(r: &mut R, hdr: &[u8; 10]) -> Option<String> {
    let major = hdr[3];
    let tag_size = synchsafe(hdr, 6).min(MAX_HEAD);
    let end = 10u64 + (tag_size as u64);
    let mut pos = 10u64;

    if major == 2 {
        let mut fhdr = [0u8; 6];
        while pos + 6 <= end {
            r.read_exact(&mut fhdr).ok()?;
            if fhdr[0] == 0 {
                break;
            }
            let size = ((fhdr[3] as usize) << 16) | ((fhdr[4] as usize) << 8) | (fhdr[5] as usize);
            let data_start = pos + 6;
            let next_pos = data_start.checked_add(size as u64)?;
            if size == 0 || next_pos > end {
                break;
            }
            if &fhdr[..3] == b"ULT" {
                let mut frame = vec![0u8; size];
                r.read_exact(&mut frame).ok()?;
                return decode_uslt(&frame);
            }
            r.seek(SeekFrom::Start(next_pos)).ok()?;
            pos = next_pos;
        }
        return None;
    }

    let synchsafe_frames = major >= 4;
    let mut fhdr = [0u8; 10];
    while pos + 10 <= end {
        r.read_exact(&mut fhdr).ok()?;
        if fhdr[0] == 0 {
            break;
        }
        let size = if synchsafe_frames {
            synchsafe(&fhdr, 4)
        } else {
            be32_usize(&fhdr, 4)
        };
        let data_start = pos + 10;
        let Some(next_pos) = data_start.checked_add(size as u64) else {
            break;
        };
        if size == 0 || next_pos > end {
            break;
        }
        if &fhdr[..4] == b"USLT" {
            let mut frame = vec![0u8; size];
            r.read_exact(&mut frame).ok()?;
            return decode_uslt(&frame);
        }
        r.seek(SeekFrom::Start(next_pos)).ok()?;
        pos = next_pos;
    }
    None
}

fn from_flac_reader<R: Read + Seek>(r: &mut R) -> Option<String> {
    let mut pos = 4u64;
    let max_end = MAX_HEAD as u64;
    let mut bhdr = [0u8; 4];
    while pos + 4 <= max_end {
        if r.read_exact(&mut bhdr).is_err() {
            break;
        }
        let header = bhdr[0];
        let last = (header & 0x80) != 0;
        let block_type = header & 0x7f;
        let len = ((bhdr[1] as usize) << 16) | ((bhdr[2] as usize) << 8) | (bhdr[3] as usize);
        let block_start = pos + 4;
        let Some(next_pos) = block_start.checked_add(len as u64) else {
            break;
        };
        if next_pos > max_end {
            break;
        }
        if block_type == 4 {
            let mut vc = vec![0u8; len];
            r.read_exact(&mut vc).ok()?;
            if let Some(l) = from_vorbis_comment(&vc) {
                return Some(l);
            }
        } else if !last {
            r.seek(SeekFrom::Start(next_pos)).ok()?;
        }
        if last {
            break;
        }
        pos = next_pos;
    }
    None
}

fn from_id3(b: &[u8]) -> Option<String> {
    let major = b[3];
    let tag_size = synchsafe(b, 6);
    let end = b.len().min(10usize.saturating_add(tag_size));
    let mut pos = 10usize;
    if major == 2 {
        return scan_frames_v22(b, pos, end);
    }
    let synchsafe_frames = major >= 4;
    while pos + 10 <= end {
        let id = &b[pos..pos + 4];
        if id[0] == 0 {
            break;
        }
        let size = if synchsafe_frames {
            synchsafe(b, pos + 4)
        } else {
            be32_usize(b, pos + 4)
        };
        let data_start = pos + 10;
        let Some(next_pos) = data_start.checked_add(size) else {
            break;
        };
        if size == 0 || next_pos > b.len() {
            break;
        }
        if id == b"USLT" {
            return decode_uslt(&b[data_start..next_pos]);
        }
        pos = next_pos;
    }
    None
}

fn scan_frames_v22(b: &[u8], mut pos: usize, end: usize) -> Option<String> {
    while pos + 6 <= end {
        let id = &b[pos..pos + 3];
        if id[0] == 0 {
            break;
        }
        let size = ((b[pos + 3] as usize) << 16) | ((b[pos + 4] as usize) << 8) | (b[pos + 5] as usize);
        let data_start = pos + 6;
        let Some(next_pos) = data_start.checked_add(size) else {
            break;
        };
        if size == 0 || next_pos > b.len() {
            break;
        }
        if id == b"ULT" {
            return decode_uslt(&b[data_start..next_pos]);
        }
        pos = next_pos;
    }
    None
}

fn decode_uslt(frame: &[u8]) -> Option<String> {
    if frame.len() < 5 {
        return None;
    }
    let enc = frame[0];
    let text_start = skip_descriptor(frame, 4, enc)?;
    if text_start >= frame.len() {
        return None;
    }
    let raw = &frame[text_start..];
    let decoded = match enc {
        1 => decode_utf16_bom(raw),
        2 => decode_utf16_be(raw),
        3 => String::from_utf8_lossy(raw).into_owned(),
        _ => raw.iter().map(|&c| c as char).collect(),
    };
    let trimmed = decoded.trim_matches(|c: char| c <= ' ');
    if trimmed.is_empty() {
        None
    } else {
        Some(trimmed.to_string())
    }
}

fn skip_descriptor(b: &[u8], mut p: usize, enc: u8) -> Option<usize> {
    let wide = enc == 1 || enc == 2;
    while p < b.len() {
        if wide {
            if p + 1 < b.len() && b[p] == 0 && b[p + 1] == 0 {
                return Some(p + 2);
            }
            p += 2;
        } else {
            if b[p] == 0 {
                return Some(p + 1);
            }
            p += 1;
        }
    }
    None
}

fn decode_utf16_bom(raw: &[u8]) -> String {
    if raw.len() >= 2 && raw[0] == 0xff && raw[1] == 0xfe {
        let units = raw[2..].chunks_exact(2).map(|c| u16::from_le_bytes([c[0], c[1]]));
        char::decode_utf16(units).map(|r| r.unwrap_or('\u{FFFD}')).collect()
    } else if raw.len() >= 2 && raw[0] == 0xfe && raw[1] == 0xff {
        decode_utf16_be(&raw[2..])
    } else {
        decode_utf16_be(raw)
    }
}

fn decode_utf16_be(raw: &[u8]) -> String {
    let units = raw.chunks_exact(2).map(|c| u16::from_be_bytes([c[0], c[1]]));
    char::decode_utf16(units).map(|r| r.unwrap_or('\u{FFFD}')).collect()
}

fn from_flac(b: &[u8]) -> Option<String> {
    let mut pos = 4usize;
    while pos + 4 <= b.len() {
        let header = b[pos];
        let last = (header & 0x80) != 0;
        let block_type = header & 0x7f;
        let len = ((b[pos + 1] as usize) << 16) | ((b[pos + 2] as usize) << 8) | (b[pos + 3] as usize);
        let block_start = pos + 4;
        let Some(next_pos) = block_start.checked_add(len) else {
            break;
        };
        if next_pos > b.len() {
            break;
        }
        if block_type == 4 {
            if let Some(l) = from_vorbis_comment(&b[block_start..next_pos]) {
                return Some(l);
            }
        }
        if last {
            break;
        }
        pos = next_pos;
    }
    None
}

fn from_vorbis_comment(block: &[u8]) -> Option<String> {
    if block.len() < 4 {
        return None;
    }
    let vendor_len = le32_usize(block, 0);
    let mut p = 4usize.checked_add(vendor_len)?;
    if p + 4 > block.len() {
        return None;
    }
    let count = le32_usize(block, p);
    p += 4;
    for _ in 0..count {
        if p + 4 > block.len() {
            break;
        }
        let clen = le32_usize(block, p);
        p += 4;
        if clen > block.len() - p {
            break;
        }
        let entry = &block[p..p + clen];
        p += clen;
        if let Some(eq) = entry.iter().position(|&c| c == b'=') {
            if eq > 0 {
                let key = &entry[..eq];
                if key.eq_ignore_ascii_case(b"LYRICS") || key.eq_ignore_ascii_case(b"UNSYNCEDLYRICS") {
                    let val = String::from_utf8_lossy(&entry[eq + 1..]);
                    let trimmed = val.trim_matches(|c: char| c <= ' ');
                    if !trimmed.is_empty() {
                        return Some(trimmed.to_string());
                    }
                }
            }
        }
    }
    None
}

#[inline]
fn synchsafe(b: &[u8], off: usize) -> usize {
    (((b[off] & 0x7f) as usize) << 21)
        | (((b[off + 1] & 0x7f) as usize) << 14)
        | (((b[off + 2] & 0x7f) as usize) << 7)
        | ((b[off + 3] & 0x7f) as usize)
}

#[inline]
fn be32_usize(b: &[u8], off: usize) -> usize {
    u32::from_be_bytes([b[off], b[off + 1], b[off + 2], b[off + 3]]) as usize
}

#[inline]
fn le32_usize(b: &[u8], off: usize) -> usize {
    u32::from_le_bytes([b[off], b[off + 1], b[off + 2], b[off + 3]]) as usize
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Cursor;

    fn synthetic_id3_with_apic(apic_len: usize) -> Vec<u8> {
        let mut frame_data = vec![3u8]; // UTF-8
        frame_data.extend_from_slice(b"eng");
        frame_data.push(0);
        frame_data.extend_from_slice(b"[00:01.00]Hello Rust");
        let apic_frame_len = if apic_len > 0 { 10 + apic_len } else { 0 };
        let tag_len = apic_frame_len + (10 + frame_data.len());
        let mut buf = Vec::with_capacity(10 + tag_len);
        buf.extend_from_slice(b"ID3\x03\x00\x00");
        buf.extend_from_slice(&[
            ((tag_len >> 21) & 0x7f) as u8,
            ((tag_len >> 14) & 0x7f) as u8,
            ((tag_len >> 7) & 0x7f) as u8,
            (tag_len & 0x7f) as u8,
        ]);
        if apic_len > 0 {
            buf.extend_from_slice(b"APIC");
            buf.extend_from_slice(&(apic_len as u32).to_be_bytes());
            buf.extend_from_slice(&[0u8; 2]);
            buf.resize(buf.len() + apic_len, 0x33);
        }
        buf.extend_from_slice(b"USLT");
        buf.extend_from_slice(&(frame_data.len() as u32).to_be_bytes());
        buf.extend_from_slice(&[0u8; 2]);
        buf.extend_from_slice(&frame_data);
        buf
    }

    fn synthetic_flac_with_padding(pad_len: usize) -> Vec<u8> {
        let mut vc = Vec::new();
        vc.extend_from_slice(&4u32.to_le_bytes());
        vc.extend_from_slice(b"test");
        vc.extend_from_slice(&2u32.to_le_bytes());
        let c1 = b"ARTIST=Someone";
        vc.extend_from_slice(&(c1.len() as u32).to_le_bytes());
        vc.extend_from_slice(c1);
        let c2 = b"unsyncedlyrics=Line 1\nLine 2 ";
        vc.extend_from_slice(&(c2.len() as u32).to_le_bytes());
        vc.extend_from_slice(c2);

        let mut flac = Vec::new();
        flac.extend_from_slice(b"fLaC");
        flac.push(1); // padding block
        flac.push(((pad_len >> 16) & 0xff) as u8);
        flac.push(((pad_len >> 8) & 0xff) as u8);
        flac.push((pad_len & 0xff) as u8);
        flac.resize(flac.len() + pad_len, 0);
        flac.push(0x84); // last block + type 4
        let len = vc.len();
        flac.push(((len >> 16) & 0xff) as u8);
        flac.push(((len >> 8) & 0xff) as u8);
        flac.push((len & 0xff) as u8);
        flac.extend_from_slice(&vc);
        flac
    }

    #[test]
    fn extracts_id3v23_uslt_utf8() {
        let buf = synthetic_id3_with_apic(0);
        assert_eq!(extract(&buf).as_deref(), Some("[00:01.00]Hello Rust"));
    }

    #[test]
    fn extracts_flac_vorbis_unsyncedlyrics() {
        let flac = synthetic_flac_with_padding(0);
        assert_eq!(extract(&flac).as_deref(), Some("Line 1\nLine 2"));
    }

    #[test]
    fn seeks_past_large_apic_and_padding_blocks() {
        let id3 = synthetic_id3_with_apic(512 * 1024);
        assert_eq!(extract_from_reader(&mut Cursor::new(&id3)).as_deref(), Some("[00:01.00]Hello Rust"));
        let flac = synthetic_flac_with_padding(512 * 1024);
        assert_eq!(extract_from_reader(&mut Cursor::new(&flac)).as_deref(), Some("Line 1\nLine 2"));
    }
}
