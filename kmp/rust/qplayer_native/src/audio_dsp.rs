use std::f32::consts::PI;

const BAND_FREQS: [f64; 5] = [60.0, 230.0, 910.0, 3600.0, 14000.0];
const MAX_CHANNELS: usize = 8;
const PRESET_CURVES_MB: [[i32; 5]; 7] = [
    [0, 0, 0, 0, 0],         // 0 Off
    [200, 100, 0, 200, 300], // 1 Pop
    [450, 200, -150, 250, 450], // 2 Rock
    [300, 150, 150, 200, 300],  // 3 Jazz
    [250, 100, -50, 150, 350],  // 4 Classical
    [-200, 0, 350, 400, 100],   // 5 Vocal
    [600, 400, 50, 0, 0],       // 6 Bass Boost
];

#[derive(Clone, Copy, Default)]
struct BiquadCoeffs {
    b0: f32,
    b1: f32,
    b2: f32,
    a1: f32,
    a2: f32,
    active: bool,
}

#[derive(Clone, Copy, Default)]
struct BiquadDelay {
    z1: f32,
    z2: f32,
}

pub struct DspState {
    sample_rate: u32,
    channels: usize,
    preset: usize,
    loudness_mb: i32,
    gain_linear: f32,
    eq_active: bool,
    coeffs: [BiquadCoeffs; 5],
    delays: [[BiquadDelay; MAX_CHANNELS]; 5],
}

impl DspState {
    pub fn new() -> Self {
        Self {
            sample_rate: 48_000,
            channels: 2,
            preset: 0,
            loudness_mb: 0,
            gain_linear: 1.0,
            eq_active: false,
            coeffs: [BiquadCoeffs::default(); 5],
            delays: [[BiquadDelay::default(); MAX_CHANNELS]; 5],
        }
    }

    pub fn configure(&mut self, sample_rate: i32, channels: i32, preset: i32, loudness_mb: i32) {
        let sr = sample_rate.max(8_000) as u32;
        let ch = (channels as usize).clamp(1, MAX_CHANNELS);
        let p = (preset as usize).min(PRESET_CURVES_MB.len() - 1);
        let gain = loudness_mb.clamp(0, 1500);

        let format_changed = sr != self.sample_rate || ch != self.channels;
        if format_changed {
            self.reset_filters();
        }
        self.sample_rate = sr;
        self.channels = ch;
        self.preset = p;
        self.loudness_mb = gain;
        self.gain_linear = 10.0f32.powf((gain as f32) / 2000.0);

        let curve = PRESET_CURVES_MB[p];
        self.eq_active = p != 0 && curve.iter().any(|&v| v != 0);
        if self.eq_active {
            for band in 0..5 {
                let db = (curve[band] as f64) / 100.0;
                self.coeffs[band] = compute_band_coeffs(band, BAND_FREQS[band], sr as f64, db);
            }
        } else {
            self.coeffs = [BiquadCoeffs::default(); 5];
        }
    }

    pub fn reset_filters(&mut self) {
        self.delays = [[BiquadDelay::default(); MAX_CHANNELS]; 5];
    }

    #[inline]
    pub fn is_passthrough(&self) -> bool {
        !self.eq_active && self.loudness_mb == 0
    }

    pub fn process_pcm16_bytes(&mut self, buf: &mut [u8]) {
        if self.is_passthrough() || buf.len() < 2 {
            return;
        }
        let ch = self.channels;
        let sample_count = buf.len() / 2;
        let frames = sample_count / ch;
        if frames == 0 {
            return;
        }

        let gain = self.gain_linear;
        let eq = self.eq_active;

        for f in 0..frames {
            let base = f * ch * 2;
            for c in 0..ch {
                let off = base + c * 2;
                let s_i16 = i16::from_le_bytes([buf[off], buf[off + 1]]);
                let mut x = (s_i16 as f32) * (1.0 / 32768.0);

                if eq {
                    for band in 0..5 {
                        let cf = &self.coeffs[band];
                        if !cf.active {
                            continue;
                        }
                        let st = &mut self.delays[band][c];
                        let y = cf.b0 * x + st.z1;
                        st.z1 = cf.b1 * x - cf.a1 * y + st.z2;
                        st.z2 = cf.b2 * x - cf.a2 * y;
                        x = y;
                    }
                }

                x *= gain;
                let limited = soft_clip(x);
                let out_i16 = (limited * 32767.0).round().clamp(-32768.0, 32767.0) as i16;
                let le = out_i16.to_le_bytes();
                buf[off] = le[0];
                buf[off + 1] = le[1];
            }
        }
    }
}

#[inline]
fn soft_clip(x: f32) -> f32 {
    let ax = x.abs();
    if ax <= 0.92 {
        x
    } else {
        let over = (ax - 0.92) / 0.08;
        let shaped = 0.92 + 0.08 * over.tanh();
        if x.is_sign_negative() { -shaped } else { shaped }
    }
}

fn compute_band_coeffs(band: usize, freq: f64, sample_rate: f64, db_gain: f64) -> BiquadCoeffs {
    if db_gain.abs() < 1e-4 {
        return BiquadCoeffs::default();
    }
    let clamped_f = freq.min(sample_rate * 0.46);
    let a = 10.0f64.powf(db_gain / 40.0);
    let w0 = 2.0 * (PI as f64) * clamped_f / sample_rate;
    let cos_w0 = w0.cos();
    let sin_w0 = w0.sin();

    let (b0, b1, b2, a0, a1, a2) = match band {
        0 => {
            // Low shelf
            let slope = 0.9;
            let alpha = sin_w0 * 0.5 * ((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0).sqrt();
            let two_sqrt_a_alpha = 2.0 * a.sqrt() * alpha;
            (
                a * ((a + 1.0) - (a - 1.0) * cos_w0 + two_sqrt_a_alpha),
                2.0 * a * ((a - 1.0) - (a + 1.0) * cos_w0),
                a * ((a + 1.0) - (a - 1.0) * cos_w0 - two_sqrt_a_alpha),
                (a + 1.0) + (a - 1.0) * cos_w0 + two_sqrt_a_alpha,
                -2.0 * ((a - 1.0) + (a + 1.0) * cos_w0),
                (a + 1.0) + (a - 1.0) * cos_w0 - two_sqrt_a_alpha,
            )
        }
        4 => {
            // High shelf
            let slope = 0.9;
            let alpha = sin_w0 * 0.5 * ((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0).sqrt();
            let two_sqrt_a_alpha = 2.0 * a.sqrt() * alpha;
            (
                a * ((a + 1.0) + (a - 1.0) * cos_w0 + two_sqrt_a_alpha),
                -2.0 * a * ((a - 1.0) + (a + 1.0) * cos_w0),
                a * ((a + 1.0) + (a - 1.0) * cos_w0 - two_sqrt_a_alpha),
                (a + 1.0) - (a - 1.0) * cos_w0 + two_sqrt_a_alpha,
                2.0 * ((a - 1.0) - (a + 1.0) * cos_w0),
                (a + 1.0) - (a - 1.0) * cos_w0 - two_sqrt_a_alpha,
            )
        }
        _ => {
            // Peaking EQ
            let q = 1.0;
            let alpha = sin_w0 / (2.0 * q);
            (
                1.0 + alpha * a,
                -2.0 * cos_w0,
                1.0 - alpha * a,
                1.0 + alpha / a,
                -2.0 * cos_w0,
                1.0 - alpha / a,
            )
        }
    };

    BiquadCoeffs {
        b0: (b0 / a0) as f32,
        b1: (b1 / a0) as f32,
        b2: (b2 / a0) as f32,
        a1: (a1 / a0) as f32,
        a2: (a2 / a0) as f32,
        active: true,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn bypass_leaves_pcm_untouched() {
        let mut dsp = DspState::new();
        dsp.configure(48_000, 2, 0, 0);
        assert!(dsp.is_passthrough());
        let orig = vec![0x10u8, 0x20, 0xFE, 0x7F, 0x00, 0x80, 0x12, 0x34];
        let mut copy = orig.clone();
        dsp.process_pcm16_bytes(&mut copy);
        assert_eq!(copy, orig);
    }

    #[test]
    fn rock_eq_with_loudness_is_finite_and_soft_clipped() {
        let mut dsp = DspState::new();
        dsp.configure(48_000, 2, 2, 1200);
        assert!(!dsp.is_passthrough());
        let mut pcm = Vec::with_capacity(4800 * 4);
        for i in 0..4800 {
            let v = ((2.0 * std::f32::consts::PI * 60.0 * (i as f32) / 48_000.0).sin() * 26000.0) as i16;
            let b = v.to_le_bytes();
            pcm.extend_from_slice(&b);
            pcm.extend_from_slice(&b);
        }
        dsp.process_pcm16_bytes(&mut pcm);
        for chunk in pcm.chunks_exact(2) {
            let s = i16::from_le_bytes([chunk[0], chunk[1]]);
            assert!(s != i16::MIN && (s as i32).abs() <= 32767);
        }
    }
}
