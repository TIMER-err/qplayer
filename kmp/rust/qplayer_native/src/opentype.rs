use std::fs::File;
use std::io::{Read, Seek, SeekFrom};
use std::path::Path;

const TAG_TTCF: u32 = 0x7474_6366; // 'ttcf'
const TAG_NAME: u32 = 0x6e61_6d65; // 'name'
const TAG_OS2: u32 = 0x4f53_2f32;  // 'OS/2'
const SFNT_TRUETYPE: u32 = 0x0001_0000;
const SFNT_OTTO: u32 = 0x4f54_544f; // 'OTTO'
const SFNT_TRUE: u32 = 0x7472_7565; // 'true'
const SFNT_TYP1: u32 = 0x7479_7031; // 'typ1'
const NAME_FAMILY: u16 = 1;
const NAME_TYPOGRAPHIC_FAMILY: u16 = 16;
const WEIGHT_NORMAL: i32 = 400;

/// Reads OpenType `family` name and `OS/2` weight using minimal seek+read calls,
/// avoiding full-file mmap of multi-megabyte CJK fonts.
pub fn read_font_face(path: &Path) -> Option<(i32, String)> {
    let mut file = File::open(path).ok()?;
    let size = file.metadata().ok()?.len();
    if size < 12 || size > i32::MAX as u64 {
        return None;
    }

    let mut hdr = [0u8; 16];
    let first_read = (size as usize).min(16);
    file.read_exact(&mut hdr[..first_read]).ok()?;

    let mut font_offset: u64 = 0;
    if u32_be(&hdr, 0) == TAG_TTCF {
        if first_read < 16 || u32_be(&hdr, 8) < 1 {
            return None;
        }
        font_offset = u32_be(&hdr, 12) as u64;
        if font_offset.checked_add(12)? > size {
            return None;
        }
        file.seek(SeekFrom::Start(font_offset)).ok()?;
        file.read_exact(&mut hdr[..12]).ok()?;
    }

    let sfnt_hdr = &hdr[..12];
    let version = u32_be(sfnt_hdr, 0);
    if version != SFNT_TRUETYPE && version != SFNT_OTTO && version != SFNT_TRUE && version != SFNT_TYP1 {
        return None;
    }

    let num_tables = u16_be(sfnt_hdr, 4) as usize;
    let dir_bytes = num_tables.checked_mul(16)?;
    if font_offset.checked_add(12)?.checked_add(dir_bytes as u64)? > size {
        return None;
    }

    let mut dir = vec![0u8; dir_bytes];
    file.seek(SeekFrom::Start(font_offset + 12)).ok()?;
    file.read_exact(&mut dir).ok()?;

    let mut name_off: Option<u64> = None;
    let mut name_len: usize = 0;
    let mut os2_off: Option<u64> = None;
    let mut os2_len: usize = 0;

    for chunk in dir.chunks_exact(16) {
        let tag = u32_be(chunk, 0);
        let off = u32_be(chunk, 8) as u64;
        let len = u32_be(chunk, 12) as usize;
        if tag == TAG_NAME {
            name_off = Some(off);
            name_len = len;
        } else if tag == TAG_OS2 {
            os2_off = Some(off);
            os2_len = len;
        }
    }

    let name_off = name_off?;
    if name_len < 6 || name_off.checked_add(name_len as u64)? > size {
        return None;
    }
    let mut name_table = vec![0u8; name_len];
    file.seek(SeekFrom::Start(name_off)).ok()?;
    file.read_exact(&mut name_table).ok()?;

    let family = parse_family_name(&name_table)?;

    let mut weight = WEIGHT_NORMAL;
    if let Some(os2_off) = os2_off {
        if os2_len >= 6 && os2_off.checked_add(6)? <= size {
            let mut os2_head = [0u8; 6];
            if file.seek(SeekFrom::Start(os2_off)).is_ok() && file.read_exact(&mut os2_head).is_ok() {
                let w = u16_be(&os2_head, 4) as i32;
                if (1..=1000).contains(&w) {
                    weight = w;
                }
            }
        }
    }

    Some((weight, family))
}

fn parse_family_name(table: &[u8]) -> Option<String> {
    if let Some(typo) = pick_name(table, NAME_TYPOGRAPHIC_FAMILY) {
        if !typo.is_empty() {
            return Some(typo);
        }
    }
    pick_name(table, NAME_FAMILY).filter(|s| !s.is_empty())
}

fn pick_name(table: &[u8], name_id: u16) -> Option<String> {
    if table.len() < 6 {
        return None;
    }
    let count = u16_be(table, 2) as usize;
    let strings_base = u16_be(table, 4) as usize;
    let mut best_rank = i32::MAX;
    let mut best_off = 0usize;
    let mut best_len = 0usize;
    let mut best_utf16 = false;
    let mut found = false;

    for i in 0..count {
        let rec = 6 + i * 12;
        if rec + 12 > table.len() {
            break;
        }
        let platform = u16_be(table, rec);
        let encoding = u16_be(table, rec + 2);
        let language = u16_be(table, rec + 4);
        let id = u16_be(table, rec + 6);
        if id != name_id {
            continue;
        }
        let (rank, utf16) = match (platform, encoding) {
            (3, 1 | 10) => (if language == 0x0409 { 0 } else { 1 }, true),
            (0, _) => (2, true),
            (1, 0) => (if language == 0 { 3 } else { 4 }, false),
            _ => continue,
        };
        if rank < best_rank {
            let len = u16_be(table, rec + 8) as usize;
            let off = strings_base.checked_add(u16_be(table, rec + 10) as usize)?;
            best_rank = rank;
            best_off = off;
            best_len = len;
            best_utf16 = utf16;
            found = true;
        }
    }

    if !found || best_len == 0 || best_off.checked_add(best_len)? > table.len() {
        return None;
    }
    let raw = &table[best_off..best_off + best_len];
    let decoded = if best_utf16 {
        decode_utf16_be(raw)
    } else {
        raw.iter().map(|&b| b as char).collect()
    };
    Some(decoded.trim_matches(|c: char| c <= ' ').to_string())
}

fn decode_utf16_be(raw: &[u8]) -> String {
    let units = raw.chunks_exact(2).map(|c| u16::from_be_bytes([c[0], c[1]]));
    char::decode_utf16(units)
        .map(|r| r.unwrap_or('\u{FFFD}'))
        .collect()
}

#[inline]
fn u16_be(b: &[u8], off: usize) -> u16 {
    u16::from_be_bytes([b[off], b[off + 1]])
}

#[inline]
fn u32_be(b: &[u8], off: usize) -> u32 {
    u32::from_be_bytes([b[off], b[off + 1], b[off + 2], b[off + 3]])
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    #[test]
    fn parses_typographic_family_and_weight_from_sfnt() {
        let mut dir = std::env::temp_dir();
        let file_path = {
            dir.push("qplayer_opentype_test.ttf");
            dir
        };

        // Build minimal SFNT with 'OS/2' (6 bytes) + 'name' table containing nameId 1 & 16.
        let os2_bytes = [0u8, 4, 0, 0, 0x02, 0xBC]; // version=4, weight=700 (0x02BC)
        let str1: Vec<u8> = "Test Family".encode_utf16().flat_map(|u| u.to_be_bytes()).collect();
        let str16: Vec<u8> = "Test Typographic".encode_utf16().flat_map(|u| u.to_be_bytes()).collect();

        let count = 2u16;
        let string_offset = (6 + 2 * 12) as u16;
        let mut name_tbl = Vec::new();
        name_tbl.extend_from_slice(&0u16.to_be_bytes());
        name_tbl.extend_from_slice(&count.to_be_bytes());
        name_tbl.extend_from_slice(&string_offset.to_be_bytes());
        // Record 0: nameId 1
        name_tbl.extend_from_slice(&3u16.to_be_bytes());
        name_tbl.extend_from_slice(&1u16.to_be_bytes());
        name_tbl.extend_from_slice(&0x0409u16.to_be_bytes());
        name_tbl.extend_from_slice(&1u16.to_be_bytes());
        name_tbl.extend_from_slice(&(str1.len() as u16).to_be_bytes());
        name_tbl.extend_from_slice(&0u16.to_be_bytes());
        // Record 1: nameId 16
        name_tbl.extend_from_slice(&3u16.to_be_bytes());
        name_tbl.extend_from_slice(&1u16.to_be_bytes());
        name_tbl.extend_from_slice(&0x0409u16.to_be_bytes());
        name_tbl.extend_from_slice(&16u16.to_be_bytes());
        name_tbl.extend_from_slice(&(str16.len() as u16).to_be_bytes());
        name_tbl.extend_from_slice(&(str1.len() as u16).to_be_bytes());
        name_tbl.extend_from_slice(&str1);
        name_tbl.extend_from_slice(&str16);

        let header_size = 12 + 2 * 16;
        let os2_off = header_size as u32;
        let name_off = (header_size + os2_bytes.len()) as u32;

        let mut sfnt = Vec::new();
        sfnt.extend_from_slice(&SFNT_TRUETYPE.to_be_bytes());
        sfnt.extend_from_slice(&2u16.to_be_bytes());
        sfnt.extend_from_slice(&[0u8; 6]);
        // Dir entry OS/2
        sfnt.extend_from_slice(&TAG_OS2.to_be_bytes());
        sfnt.extend_from_slice(&0u32.to_be_bytes());
        sfnt.extend_from_slice(&os2_off.to_be_bytes());
        sfnt.extend_from_slice(&(os2_bytes.len() as u32).to_be_bytes());
        // Dir entry name
        sfnt.extend_from_slice(&TAG_NAME.to_be_bytes());
        sfnt.extend_from_slice(&0u32.to_be_bytes());
        sfnt.extend_from_slice(&name_off.to_be_bytes());
        sfnt.extend_from_slice(&(name_tbl.len() as u32).to_be_bytes());
        sfnt.extend_from_slice(&os2_bytes);
        sfnt.extend_from_slice(&name_tbl);

        {
            let mut f = File::create(&file_path).unwrap();
            f.write_all(&sfnt).unwrap();
        }
        let parsed = read_font_face(&file_path).unwrap();
        let _ = std::fs::remove_file(&file_path);
        assert_eq!(parsed, (700, "Test Typographic".to_string()));
    }
}
