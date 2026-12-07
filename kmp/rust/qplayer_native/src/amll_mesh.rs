/// Evaluates AMLL bicubic Hermite patch mesh vertices and texture coordinates matching
/// `dev.t1m3.qplayer.lyric.AMLLMeshGradient`.
///
/// `cp_flat` stores `width * height` control points row-major (`cy * width + cx`),
/// each as 6 `f64` values `[x, y, ux, uy, vx, vy]`.
pub fn eval_mesh(
    cp_flat: &[f64],
    width: usize,
    height: usize,
    subdivisions: usize,
    positions: &mut [f32],
    tex_coords: &mut [f32],
) -> bool {
    if width < 2 || height < 2 || subdivisions < 2 {
        return false;
    }
    let Some(cp_count) = width.checked_mul(height).and_then(|n| n.checked_mul(6)) else {
        return false;
    };
    if cp_flat.len() != cp_count {
        return false;
    }
    let vertex_w = (height - 1) * subdivisions;
    let vertex_h = (width - 1) * subdivisions;
    let Some(out_len) = vertex_w.checked_mul(vertex_h).and_then(|n| n.checked_mul(2)) else {
        return false;
    };
    if positions.len() != out_len || tex_coords.len() != out_len {
        return false;
    }

    let inv_sub = 1.0 / ((subdivisions - 1) as f64);
    let inv_tw = 1.0 / (((subdivisions - 1) * (height - 1)) as f64);
    let inv_th = 1.0 / (((subdivisions - 1) * (width - 1)) as f64);

    // Precompute Hermite basis weights once per subdivision instead of vertex-by-vertex.
    let mut basis = Vec::with_capacity(subdivisions);
    for i in 0..subdivisions {
        let t = (i as f64) * inv_sub;
        let t2 = t * t;
        let t3 = t2 * t;
        basis.push([
            2.0 * t3 - 3.0 * t2 + 1.0,
            t3 - 2.0 * t2 + t,
            -2.0 * t3 + 3.0 * t2,
            t3 - t2,
        ]);
    }

    let stride = width * 6;
    for x in 0..(width - 1) {
        let sx = (x as f64) / ((width - 1) as f64);
        let base_vy = x * subdivisions;
        for y in 0..(height - 1) {
            let sy = (y as f64) / ((height - 1) as f64);
            let base_vx = y * subdivisions;
            let row0 = y * stride + x * 6;
            let row1 = (y + 1) * stride + x * 6;
            let p00 = &cp_flat[row0..row0 + 6];
            let p10 = &cp_flat[row0 + 6..row0 + 12];
            let p01 = &cp_flat[row1..row1 + 6];
            let p11 = &cp_flat[row1 + 6..row1 + 12];

            for u in 0..subdivisions {
                let hv = basis[u];
                let vx = base_vx + u;
                let tc_y = ((1.0 - sy - (u as f64) * inv_tw) as f32) * 32.0;

                for v in 0..subdivisions {
                    let hu = basis[v];
                    let vy = base_vy + v;
                    let idx = (vx + vy * vertex_w) * 2;

                    // Axis 0 (X)
                    let q0_x = hu[0] * p00[0] + hu[1] * p00[2] + hu[2] * p10[0] + hu[3] * p10[2];
                    let q1_x = hu[0] * p01[0] + hu[1] * p01[2] + hu[2] * p11[0] + hu[3] * p11[2];
                    let r0_x = hu[0] * p00[4] + hu[2] * p10[4];
                    let r1_x = hu[0] * p01[4] + hu[2] * p11[4];
                    positions[idx] = (hv[0] * q0_x + hv[1] * r0_x + hv[2] * q1_x + hv[3] * r1_x) as f32;

                    // Axis 1 (Y)
                    let q0_y = hu[0] * p00[1] + hu[1] * p00[3] + hu[2] * p10[1] + hu[3] * p10[3];
                    let q1_y = hu[0] * p01[1] + hu[1] * p01[3] + hu[2] * p11[1] + hu[3] * p11[3];
                    let r0_y = hu[0] * p00[5] + hu[2] * p10[5];
                    let r1_y = hu[0] * p01[5] + hu[2] * p11[5];
                    positions[idx + 1] = (hv[0] * q0_y + hv[1] * r0_y + hv[2] * q1_y + hv[3] * r1_y) as f32;

                    tex_coords[idx] = ((sx + (v as f64) * inv_th) as f32) * 32.0;
                    tex_coords[idx + 1] = tc_y;
                }
            }
        }
    }
    true
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn evaluates_identity_grid_corners() {
        let mut cp = Vec::new();
        for cy in 0..2 {
            for cx in 0..2 {
                let x = if cx == 0 { -1.0 } else { 1.0 };
                let y = if cy == 0 { -1.0 } else { 1.0 };
                cp.extend_from_slice(&[x, y, 2.0, 0.0, 0.0, 2.0]);
            }
        }
        let sub = 24;
        let len = sub * sub * 2;
        let mut pos = vec![0f32; len];
        let mut tc = vec![0f32; len];
        assert!(eval_mesh(&cp, 2, 2, sub, &mut pos, &mut tc));
        assert!((pos[0] + 1.0).abs() < 1e-6);
        assert!((pos[1] + 1.0).abs() < 1e-6);
        assert!((pos[len - 2] - 1.0).abs() < 1e-6);
        assert!((pos[len - 1] - 1.0).abs() < 1e-6);
        assert!((tc[0] - 0.0).abs() < 1e-6);
        assert!((tc[1] - 32.0).abs() < 1e-6);
    }
}
