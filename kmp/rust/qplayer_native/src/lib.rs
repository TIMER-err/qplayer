mod amll_mesh;
mod audio_dsp;
mod audio_meta;
mod color_extract;
mod embedded_lyrics;
mod halo_blur;
mod library_index;
mod lyric_parser;
mod opentype;

use audio_dsp::DspState;
use jni::objects::{JByteArray, JByteBuffer, JClass, JDoubleArray, JFloatArray, JIntArray, JString, ReleaseMode};
use jni::sys::{jboolean, jbyteArray, jfloat, jint, jintArray, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use std::path::Path;

#[no_mangle]
pub unsafe extern "system" fn Java_dev_t1m3_qplayer_bridge_QPlayerNative_nativeHaloBlur(
    mut env: JNIEnv,
    _class: JClass,
    pixels: JIntArray,
    width: jint,
    height: jint,
    sigma: jfloat,
) -> jboolean {
    if pixels.is_null() || width <= 0 || height <= 0 {
        return JNI_FALSE;
    }
    let Some(expected) = (width as usize).checked_mul(height as usize) else {
        return JNI_FALSE;
    };
    let Ok(mut elems) = env.get_array_elements(&pixels, ReleaseMode::CopyBack) else {
        return JNI_FALSE;
    };
    if elems.len() != expected {
        elems.discard();
        return JNI_FALSE;
    }
    let slice = std::slice::from_raw_parts_mut(elems.as_ptr() as *mut u32, elems.len());
    if halo_blur::blur(slice, width as usize, height as usize, sigma) {
        JNI_TRUE
    } else {
        elems.discard();
        JNI_FALSE
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_t1m3_qplayer_bridge_QPlayerNative_nativeDominantRgb(
    mut env: JNIEnv,
    _class: JClass,
    pixels: JIntArray,
) -> jint {
    if pixels.is_null() {
        return -1;
    }
    let Ok(elems) = env.get_array_elements(&pixels, ReleaseMode::NoCopyBack) else {
        return -1;
    };
    let slice = std::slice::from_raw_parts(elems.as_ptr() as *const u32, elems.len());
    color_extract::dominant_rgb(slice)
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_t1m3_qplayer_bridge_QPlayerNative_nativeReadFontFace(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    if path.is_null() {
        return std::ptr::null_mut();
    }
    let Ok(path_jstr) = env.get_string(&path) else {
        return std::ptr::null_mut();
    };
    let path_str: String = path_jstr.into();
    let Some((weight, family)) = opentype::read_font_face(Path::new(&path_str)) else {
        return std::ptr::null_mut();
    };
    let encoded = format!("{weight}\t{family}");
    env.new_string(encoded)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_t1m3_qplayer_bridge_QPlayerNative_nativeExtractEmbeddedLyrics(
    mut env: JNIEnv,
    _class: JClass,
    head: JByteArray,
) -> jstring {
    if head.is_null() {
        return std::ptr::null_mut();
    }
    let Ok(elems) = env.get_array_elements(&head, ReleaseMode::NoCopyBack) else {
        return std::ptr::null_mut();
    };
    let slice = std::slice::from_raw_parts(elems.as_ptr() as *const u8, elems.len());
    let Some(lyrics) = embedded_lyrics::extract(slice) else {
        return std::ptr::null_mut();
    };
    env.new_string(lyrics)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_t1m3_qplayer_bridge_QPlayerNative_nativeExtractEmbeddedLyricsFd(
    env: JNIEnv,
    _class: JClass,
    fd: jint,
) -> jstring {
    let Some(lyrics) = embedded_lyrics::extract_from_fd(fd) else {
        return std::ptr::null_mut();
    };
    env.new_string(lyrics)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_t1m3_qplayer_bridge_QPlayerNative_nativeBuildAmllMesh(
    mut env: JNIEnv,
    _class: JClass,
    cp_flat: JDoubleArray,
    width: jint,
    height: jint,
    subdivisions: jint,
    positions: JFloatArray,
    tex_coords: JFloatArray,
) -> jboolean {
    if cp_flat.is_null() || positions.is_null() || tex_coords.is_null() {
        return JNI_FALSE;
    }
    if width < 2 || height < 2 || subdivisions < 2 {
        return JNI_FALSE;
    }
    let Ok(cp_elems) = env.get_array_elements(&cp_flat, ReleaseMode::NoCopyBack) else {
        return JNI_FALSE;
    };
    let Ok(mut pos_elems) = env.get_array_elements(&positions, ReleaseMode::CopyBack) else {
        return JNI_FALSE;
    };
    let Ok(mut tc_elems) = env.get_array_elements(&tex_coords, ReleaseMode::CopyBack) else {
        pos_elems.discard();
        return JNI_FALSE;
    };
    let cp_slice = std::slice::from_raw_parts(cp_elems.as_ptr(), cp_elems.len());
    let pos_slice = std::slice::from_raw_parts_mut(pos_elems.as_ptr(), pos_elems.len());
    let tc_slice = std::slice::from_raw_parts_mut(tc_elems.as_ptr(), tc_elems.len());
    if amll_mesh::eval_mesh(
        cp_slice,
        width as usize,
        height as usize,
        subdivisions as usize,
        pos_slice,
        tc_slice,
    ) {
        JNI_TRUE
    } else {
        pos_elems.discard();
        tc_elems.discard();
        JNI_FALSE
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_t1m3_qplayer_bridge_QPlayerNative_nativeReadAudioMetaFd(
    env: JNIEnv,
    _class: JClass,
    fd: jint,
) -> jbyteArray {
    let Some(bytes) = audio_meta::read_from_fd(fd) else {
        return std::ptr::null_mut();
    };
    env.byte_array_from_slice(&bytes)
        .map(|a| a.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_t1m3_qplayer_bridge_QPlayerNative_nativeReadAudioMetaPath(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jbyteArray {
    if path.is_null() {
        return std::ptr::null_mut();
    }
    let Ok(p) = env.get_string(&path) else {
        return std::ptr::null_mut();
    };
    let ps: String = p.into();
    let Some(bytes) = audio_meta::read_from_path(Path::new(&ps)) else {
        return std::ptr::null_mut();
    };
    env.byte_array_from_slice(&bytes)
        .map(|a| a.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_t1m3_qplayer_bridge_QPlayerNative_nativeParseYrc(
    mut env: JNIEnv,
    _class: JClass,
    content: JString,
) -> jbyteArray {
    if content.is_null() {
        return std::ptr::null_mut();
    }
    let Ok(s) = env.get_string(&content) else {
        return std::ptr::null_mut();
    };
    let text: String = s.into();
    let blob = lyric_parser::parse_yrc(&text);
    env.byte_array_from_slice(&blob)
        .map(|a| a.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_t1m3_qplayer_bridge_QPlayerNative_nativeParseLrc(
    mut env: JNIEnv,
    _class: JClass,
    content: JString,
) -> jbyteArray {
    if content.is_null() {
        return std::ptr::null_mut();
    }
    let Ok(s) = env.get_string(&content) else {
        return std::ptr::null_mut();
    };
    let text: String = s.into();
    let blob = lyric_parser::parse_lrc(&text);
    env.byte_array_from_slice(&blob)
        .map(|a| a.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_t1m3_qplayer_bridge_QPlayerNative_nativeFilterPackedTracks(
    mut env: JNIEnv,
    _class: JClass,
    haystack: JByteArray,
    query: JString,
) -> jintArray {
    if haystack.is_null() || query.is_null() {
        return std::ptr::null_mut();
    }
    let Ok(q_jstr) = env.get_string(&query) else {
        return std::ptr::null_mut();
    };
    let q_str: String = q_jstr.into();
    let Ok(elems) = env.get_array_elements(&haystack, ReleaseMode::NoCopyBack) else {
        return std::ptr::null_mut();
    };
    let slice = std::slice::from_raw_parts(elems.as_ptr() as *const u8, elems.len());
    let matches = library_index::filter_packed_tracks(slice, &q_str);
    let Ok(arr) = env.new_int_array(matches.len() as i32) else {
        return std::ptr::null_mut();
    };
    if !matches.is_empty() && env.set_int_array_region(&arr, 0, &matches).is_err() {
        return std::ptr::null_mut();
    }
    arr.into_raw()
}

#[no_mangle]
pub extern "system" fn Java_dev_t1m3_qplayer_bridge_QPlayerNative_nativeDspCreate(
    _env: JNIEnv,
    _class: JClass,
) -> jlong {
    Box::into_raw(Box::new(DspState::new())) as jlong
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_t1m3_qplayer_bridge_QPlayerNative_nativeDspDestroy(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle != 0 {
        drop(Box::from_raw(handle as *mut DspState));
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_t1m3_qplayer_bridge_QPlayerNative_nativeDspConfigure(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    sample_rate: jint,
    channels: jint,
    preset: jint,
    loudness_mb: jint,
) {
    if handle == 0 {
        return;
    }
    let state = &mut *(handle as *mut DspState);
    state.configure(sample_rate, channels, preset, loudness_mb);
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_t1m3_qplayer_bridge_QPlayerNative_nativeDspResetFilters(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle == 0 {
        return;
    }
    let state = &mut *(handle as *mut DspState);
    state.reset_filters();
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_t1m3_qplayer_bridge_QPlayerNative_nativeDspProcessPcm16(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    direct_buf: JByteBuffer,
    byte_count: jint,
) {
    if handle == 0 || direct_buf.is_null() || byte_count <= 0 {
        return;
    }
    let state = &mut *(handle as *mut DspState);
    if state.is_passthrough() {
        return;
    }
    let Ok(ptr) = env.get_direct_buffer_address(&direct_buf) else {
        return;
    };
    let Ok(cap) = env.get_direct_buffer_capacity(&direct_buf) else {
        return;
    };
    let len = (byte_count as usize).min(cap);
    let slice = std::slice::from_raw_parts_mut(ptr, len);
    state.process_pcm16_bytes(slice);
}
