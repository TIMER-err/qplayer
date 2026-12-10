# qplayer_native (Optional Android Rust JNI Acceleration)

`qplayer_native` provides optional native `arm64-v8a` JNI implementations for hot CPU and I/O paths on Android while preserving identical pure-Java fallbacks whenever `libqplayer_native.so` is absent (e.g., Desktop, JVM unit tests, or builds compiled without Rust/NDK).

## Accelerated Paths

- `EmbeddedLyrics` (`extract` + `extractFromFd`): seeks directly past large ID3v2 `APIC` / FLAC `PADDING` & `PICTURE` blocks via `dup(fd)` instead of buffering up to 4 MB into Java `byte[]`.
- `AudioMeta` (`readAudioMetaPath` + `readAudioMetaFd` / `AndroidMetadataReader`): reads tags, duration, and primary cover art in-process via `lofty`, avoiding cross-process `MediaMetadataRetriever` Binder IPC (falling back to `MediaMetadataRetriever` for unsupported containers).
- `LyricParsers` (`parseYrc` + `parseLrc` / `LyricLinesCodec`): zero-regex state-machine YRC, LRC, and enhanced-LRC parsers serialized into a compact binary stream.
- `LibraryIndex` (`LibraryCache` binary `library.qbin` + `filterPackedTracks`): binary library index cache (with automatic legacy `library.json` migration fallback) and case-insensitive UTF-8 search across packed track metadata.
- `AudioDSP` (`dspCreate`/`dspConfigure`/`dspProcessPcm16` / `RustDspAudioProcessor`): zero-copy in-place 5-band RBJ biquad equalizer + loudness gain + tanh soft-clipper on PCM16 `DirectByteBuffer`s (ready to attach to ExoPlayer's `DefaultAudioSink` pipeline).
- `AndroidColorExtractor` (`dominantRgb`): saturation*value weighted 24-bin HSV hue histogram matching `SkRGBToHSV` with zero per-pixel JNI calls.
- `OpenTypeFace` (`readFontFace`): reads only `name` and `OS/2` OpenType tables via `seek + read_exact`, avoiding full-file `mmap` of multi-megabyte CJK fonts.
- `LyricHaloBlur` (`blur`): 3-pass separable box blur with reusable `thread_local!` scratch buffers, row-by-row stride-1 vertical accumulation, and exact fixed-point reciprocal division.
- `AMLLMeshGradient` (`build`): precomputes Hermite basis polynomials and evaluates bicubic patch mesh vertices and texture coordinates natively.

## Building

Gradle builds work out of the box without Rust or Android NDK (Java fallbacks are used automatically). To bundle `libqplayer_native.so` for Android `arm64-v8a`:

```powershell
rustup target add aarch64-linux-android
./kmp/rust/build-android.ps1
```

This compiles `release` (`lto = true`, `strip = true`, `panic = "abort"`) and copies `libqplayer_native.so` into `kmp/androidApp/src/main/jniLibs/arm64-v8a/`.
