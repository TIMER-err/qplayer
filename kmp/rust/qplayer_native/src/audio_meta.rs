use lofty::picture::PictureType;
use lofty::prelude::{Accessor, AudioFile, TaggedFileExt};
use lofty::probe::Probe;
use std::io::{BufReader, Read, Seek};
use std::path::Path;

#[cfg(unix)]
extern "C" {
    fn dup(oldfd: std::os::raw::c_int) -> std::os::raw::c_int;
}

/// Reads title, artist, album, duration_ms and primary cover art in one native pass,
/// returning packed binary:
/// `[durationMs: i64 BE][titleLen: u32 BE][title][artistLen: u32 BE][artist][albumLen: u32 BE][album][coverLen: u32 BE][cover]`.
pub fn read_from_path(path: &Path) -> Option<Vec<u8>> {
    let file = std::fs::File::open(path).ok()?;
    read_from_reader(file)
}

#[cfg(unix)]
pub fn read_from_fd(fd: i32) -> Option<Vec<u8>> {
    use std::os::unix::io::FromRawFd;
    if fd < 0 {
        return None;
    }
    let dup_fd = unsafe { dup(fd) };
    if dup_fd < 0 {
        return None;
    }
    let file = unsafe { std::fs::File::from_raw_fd(dup_fd) };
    read_from_reader(file)
}

#[cfg(not(unix))]
pub fn read_from_fd(_fd: i32) -> Option<Vec<u8>> {
    None
}

pub fn read_from_reader<R: Read + Seek>(r: R) -> Option<Vec<u8>> {
    let tagged = Probe::new(BufReader::new(r)).guess_file_type().ok()?.read().ok()?;
    let duration_ms = tagged
        .properties()
        .duration()
        .as_millis()
        .min(i64::MAX as u128) as i64;
    let tag = tagged.primary_tag().or_else(|| tagged.first_tag());
    let title = tag
        .and_then(|t| t.title())
        .map(|s| s.trim().to_string())
        .unwrap_or_default();
    let artist = tag
        .and_then(|t| t.artist())
        .map(|s| s.trim().to_string())
        .unwrap_or_default();
    let album = tag
        .and_then(|t| t.album())
        .map(|s| s.trim().to_string())
        .unwrap_or_default();
    let cover: &[u8] = tag
        .and_then(|t| {
            t.pictures()
                .iter()
                .find(|p| p.pic_type() == PictureType::CoverFront)
                .or_else(|| t.pictures().first())
        })
        .map(|p| p.data())
        .unwrap_or(&[]);

    let cap = 8 + 16 + title.len() + artist.len() + album.len() + cover.len();
    let mut out = Vec::with_capacity(cap);
    out.extend_from_slice(&duration_ms.to_be_bytes());
    write_blob(&mut out, title.as_bytes());
    write_blob(&mut out, artist.as_bytes());
    write_blob(&mut out, album.as_bytes());
    write_blob(&mut out, cover);
    Some(out)
}

#[inline]
fn write_blob(out: &mut Vec<u8>, data: &[u8]) {
    out.extend_from_slice(&(data.len() as u32).to_be_bytes());
    out.extend_from_slice(data);
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Cursor;

    #[test]
    fn reads_flac_tags_and_cover() {
        // Minimal valid fLaC stream: STREAMINFO (type 0, 34 bytes) + VORBIS_COMMENT (type 4) + PICTURE (type 6).
        let mut streaminfo = [0u8; 34];
        // Sample rate 44100 Hz (20 bits), 2 channels, 16 bps, 44100 samples => 1000 ms duration
        // Bytes 10..17 hold sample_rate(20) | channels-1(3) | bps-1(5) | total_samples(36)
        let packed: u64 = (44100u64 << 44) | (1u64 << 41) | (15u64 << 36) | 44100u64;
        streaminfo[10..18].copy_from_slice(&packed.to_be_bytes());

        let mut vc = Vec::new();
        vc.extend_from_slice(&4u32.to_le_bytes());
        vc.extend_from_slice(b"test");
        vc.extend_from_slice(&3u32.to_le_bytes());
        for tag in [b"TITLE=Night Song".as_slice(), b"ARTIST=Rust", b"ALBUM=AlbumX"] {
            vc.extend_from_slice(&(tag.len() as u32).to_le_bytes());
            vc.extend_from_slice(tag);
        }

        let mut pic = Vec::new();
        pic.extend_from_slice(&3u32.to_be_bytes()); // CoverFront
        let mime = b"image/jpeg";
        pic.extend_from_slice(&(mime.len() as u32).to_be_bytes());
        pic.extend_from_slice(mime);
        pic.extend_from_slice(&0u32.to_be_bytes()); // desc
        pic.extend_from_slice(&[0u8; 16]); // width, height, depth, colors
        let img = [0xFFu8, 0xD8, 0xFF, 0xD9];
        pic.extend_from_slice(&(img.len() as u32).to_be_bytes());
        pic.extend_from_slice(&img);

        let mut flac = Vec::new();
        flac.extend_from_slice(b"fLaC");
        push_block(&mut flac, 0, false, &streaminfo);
        push_block(&mut flac, 4, false, &vc);
        push_block(&mut flac, 6, true, &pic);

        let blob = read_from_reader(Cursor::new(flac)).expect("lofty parses minimal flac");
        let dur = i64::from_be_bytes(blob[0..8].try_into().unwrap());
        assert_eq!(dur, 1000);
        let tlen = u32::from_be_bytes(blob[8..12].try_into().unwrap()) as usize;
        assert_eq!(&blob[12..12 + tlen], b"Night Song");
    }

    fn push_block(out: &mut Vec<u8>, btype: u8, last: bool, payload: &[u8]) {
        out.push(btype | if last { 0x80 } else { 0 });
        let n = payload.len();
        out.push(((n >> 16) & 0xff) as u8);
        out.push(((n >> 8) & 0xff) as u8);
        out.push((n & 0xff) as u8);
        out.extend_from_slice(payload);
    }
}
