const HUE_BINS: usize = 24;

/// Extracts a vibrant 24-bit RGB seed color (0xRRGGBB) from ARGB pixels using the same
/// 24-bin saturation*value weighted hue histogram as `AndroidColorExtractor`.
/// Returns `-1` when `pixels` is empty.
pub fn dominant_rgb(pixels: &[u32]) -> i32 {
    if pixels.is_empty() {
        return -1;
    }

    let mut bin_weight = [0.0f64; HUE_BINS];
    let mut bin_r = [0.0f64; HUE_BINS];
    let mut bin_g = [0.0f64; HUE_BINS];
    let mut bin_b = [0.0f64; HUE_BINS];
    let mut avg_r = 0.0f64;
    let mut avg_g = 0.0f64;
    let mut avg_b = 0.0f64;

    for &p in pixels {
        let r_u = (p >> 16) & 0xff;
        let g_u = (p >> 8) & 0xff;
        let b_u = p & 0xff;
        let r = r_u as f64;
        let g = g_u as f64;
        let b = b_u as f64;
        avg_r += r;
        avg_g += g;
        avg_b += b;

        let (hue, sat, val) = rgb_to_hsv_u8(r_u, g_u, b_u);
        if sat < 0.2f32 || val < 0.15f32 || val > 0.95f32 {
            continue;
        }
        let w = (sat * val) as f64;
        let bin = ((hue / 360.0f32 * (HUE_BINS as f32)) as usize) % HUE_BINS;
        bin_weight[bin] += w;
        bin_r[bin] += r * w;
        bin_g[bin] += g * w;
        bin_b[bin] += b * w;
    }

    let mut best: Option<usize> = None;
    for i in 0..HUE_BINS {
        if best.map_or(true, |b| bin_weight[i] > bin_weight[b]) {
            best = Some(i);
        }
    }

    if let Some(best_idx) = best {
        let w = bin_weight[best_idx];
        if w > 0.0 {
            return pack_rgb(
                (bin_r[best_idx] / w) as i32,
                (bin_g[best_idx] / w) as i32,
                (bin_b[best_idx] / w) as i32,
            );
        }
    }

    let n = pixels.len() as f64;
    pack_rgb((avg_r / n) as i32, (avg_g / n) as i32, (avg_b / n) as i32)
}

#[inline]
fn rgb_to_hsv_u8(r: u32, g: u32, b: u32) -> (f32, f32, f32) {
    let max = r.max(g).max(b);
    let min = r.min(g).min(b);
    let delta = max - min;
    let val = (max as f32) / 255.0f32;
    let sat = if max == 0 { 0.0f32 } else { (delta as f32) / (max as f32) };
    let hue = if delta == 0 {
        0.0f32
    } else {
        let df = delta as f32;
        let mut h = if max == r {
            ((g as i32 - b as i32) as f32) / df
        } else if max == g {
            2.0f32 + ((b as i32 - r as i32) as f32) / df
        } else {
            4.0f32 + ((r as i32 - g as i32) as f32) / df
        };
        h *= 60.0f32;
        if h < 0.0f32 {
            h += 360.0f32;
        }
        h
    };
    (hue, sat, val)
}

#[inline]
fn pack_rgb(r: i32, g: i32, b: i32) -> i32 {
    (r.clamp(0, 255) << 16) | (g.clamp(0, 255) << 8) | b.clamp(0, 255)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn picks_vibrant_color_over_gray_background() {
        let mut pixels = vec![0xff20_2020u32; 900];
        pixels.extend(std::iter::repeat(0xff28_64dc).take(124));
        assert_eq!(dominant_rgb(&pixels), 0x28_64dc);
    }

    #[test]
    fn falls_back_to_average_when_neutral() {
        let pixels = vec![0xff80_8080u32; 16];
        assert_eq!(dominant_rgb(&pixels), 0x80_8080);
        assert_eq!(dominant_rgb(&[]), -1);
    }
}
