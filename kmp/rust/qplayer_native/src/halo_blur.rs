const RECIP_SHIFT: u32 = 40;

use std::cell::RefCell;

thread_local! {
    static SCRATCH: RefCell<Vec<u32>> = const { RefCell::new(Vec::new()) };
    static COL_SUM: RefCell<Vec<u64>> = const { RefCell::new(Vec::new()) };
}

/// Replaces ARGB pixels with white pixels whose alpha approximates a Gaussian blur
/// of the original alpha channel, matching `dev.t1m3.qplayer.lyric.LyricHaloBlur`.
///
/// Uses row-by-row stride-1 vertical accumulation and exact fixed-point reciprocal
/// division for cache locality and ARM64 NEON auto-vectorization.
pub fn blur(pixels: &mut [u32], width: usize, height: usize, sigma: f32) -> bool {
    if width == 0 || height == 0 || !sigma.is_finite() || sigma < 0.0 {
        return false;
    }
    let Some(expected) = width.checked_mul(height) else {
        return false;
    };
    if pixels.len() != expected {
        return false;
    }

    let variance = (sigma as f64) * (sigma as f64);
    let mut narrow = (4.0 * variance + 1.0).sqrt() as i32;
    if (narrow & 1) == 0 {
        narrow -= 1;
    }
    let narrow_passes = (((12.0 * variance
        - 3.0 * (narrow as f64) * (narrow as f64)
        - 12.0 * (narrow as f64)
        - 9.0)
        / (-4.0 * (narrow as f64) - 4.0))
        + 0.5)
        .floor() as i32;

    // Carry fractional coverage between passes to avoid quantizing soft tails early.
    for px in pixels.iter_mut() {
        *px = (*px >> 24) << 8;
    }

    SCRATCH.with(|s_cell| {
        COL_SUM.with(|c_cell| {
            let mut scratch_vec = s_cell.borrow_mut();
            if scratch_vec.len() < expected {
                scratch_vec.resize(expected, 0);
            }
            let scratch = &mut scratch_vec[..expected];

            let mut col_vec = c_cell.borrow_mut();
            if col_vec.len() < width {
                col_vec.resize(width, 0);
            }
            let col_sum = &mut col_vec[..width];

            for pass in 0..3 {
                let radius = ((narrow >> 1) + if pass < narrow_passes { 0 } else { 1 }).max(0) as usize;
                if radius == 0 {
                    continue;
                }
                box_blur_horizontal(pixels, scratch, width, height, radius);
                box_blur_vertical(scratch, pixels, width, height, radius, col_sum);
            }
        });
    });

    for px in pixels.iter_mut() {
        *px = (((*px + 128) >> 8) << 24) | 0x00ff_ffff;
    }
    true
}

#[inline]
fn div_round_exact(numerator: u64, diameter: u64, recip: u64) -> u32 {
    if recip != 0 {
        ((numerator * recip) >> RECIP_SHIFT) as u32
    } else {
        (numerator / diameter) as u32
    }
}

#[inline]
fn reciprocal_for(diameter: u64) -> u64 {
    // Mathematically exact for sum <= diameter * 65536 when diameter <= 1024.
    if diameter <= 1024 {
        ((1u64 << RECIP_SHIFT) + diameter - 1) / diameter
    } else {
        0
    }
}

fn box_blur_horizontal(src: &[u32], dst: &mut [u32], width: usize, height: usize, radius: usize) {
    let diameter = (radius * 2 + 1) as u64;
    let half = diameter / 2;
    let recip = reciprocal_for(diameter);

    for y in 0..height {
        let start = y * width;
        let src_line = &src[start..start + width];
        let dst_line = &mut dst[start..start + width];
        let mut sum: u64 = 0;
        let init_end = radius.min(width - 1);
        for &v in &src_line[..=init_end] {
            sum += v as u64;
        }
        for x in 0..width {
            dst_line[x] = div_round_exact(sum + half, diameter, recip);
            if x >= radius {
                sum -= src_line[x - radius] as u64;
            }
            let next = x + radius + 1;
            if next < width {
                sum += src_line[next] as u64;
            }
        }
    }
}

fn box_blur_vertical(
    src: &[u32],
    dst: &mut [u32],
    width: usize,
    height: usize,
    radius: usize,
    col_sum: &mut [u64],
) {
    let diameter = (radius * 2 + 1) as u64;
    let half = diameter / 2;
    let recip = reciprocal_for(diameter);

    col_sum.fill(0);
    let init_end = radius.min(height - 1);
    for y in 0..=init_end {
        let row = &src[y * width..(y + 1) * width];
        for (acc, &px) in col_sum.iter_mut().zip(row.iter()) {
            *acc += px as u64;
        }
    }

    for y in 0..height {
        let dst_row = &mut dst[y * width..(y + 1) * width];
        for (out, &sum) in dst_row.iter_mut().zip(col_sum.iter()) {
            *out = div_round_exact(sum + half, diameter, recip);
        }
        if y >= radius {
            let sub_row = &src[(y - radius) * width..(y - radius + 1) * width];
            for (acc, &px) in col_sum.iter_mut().zip(sub_row.iter()) {
                *acc -= px as u64;
            }
        }
        let next = y + radius + 1;
        if next < height {
            let add_row = &src[next * width..(next + 1) * width];
            for (acc, &px) in col_sum.iter_mut().zip(add_row.iter()) {
                *acc += px as u64;
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn thin_stroke_matches_java_profile() {
        let width = 45usize;
        let height = 33usize;
        let center = width / 2;
        let mut pixels = vec![0u32; width * height];
        for y in 2..(height - 2) {
            pixels[y * width + center] = 0xffff_ffff;
        }
        assert!(blur(&mut pixels, width, height, 4.0));
        let row = (height / 2) * width;
        let peak = pixels[row + center] >> 24;
        assert!(peak > 15 && peak < 45, "unexpected peak alpha: {peak}");
        let mut prev = peak;
        for x in 1..=15 {
            let right = pixels[row + center + x] >> 24;
            let left = pixels[row + center - x] >> 24;
            assert_eq!(right, left);
            assert!(right <= prev);
            prev = right;
        }
        assert!((pixels[row + center + 4] >> 24) > 0);
        assert_eq!(0, pixels[row] >> 24);
    }

    #[test]
    fn reciprocal_matches_exact_division() {
        for r in 1u64..=511 {
            let d = 2 * r + 1;
            let recip = reciprocal_for(d);
            assert_ne!(recip, 0);
            let half = d / 2;
            for sample in [0u64, 256, d * 255 * 256] {
                assert_eq!(
                    div_round_exact(sample + half, d, recip),
                    ((sample + half) / d) as u32
                );
            }
        }
    }
}
