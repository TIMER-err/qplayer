include(ExternalProject)

set(ffmpeg_version 9.1)
set(ffmpeg_sha256 1a4d394ae63d190a526cd052eb4415c156b5c5e2df37efab41a7de0b8fde2433)
set(ffmpeg_root "${CMAKE_CURRENT_BINARY_DIR}/ffmpeg")
set(ffmpeg_install "${ffmpeg_root}/install")

if(WIN32)
    if(NOT MSVC)
        message(FATAL_ERROR "FFmpeg on Windows requires the MSVC toolchain")
    endif()
    find_program(ffmpeg_bash NAMES bash.exe
        HINTS "$ENV{QPLAYER_MSYS2_ROOT}/usr/bin" "C:/msys64/usr/bin"
        NO_DEFAULT_PATH)
    if(NOT ffmpeg_bash)
        message(FATAL_ERROR "Set QPLAYER_MSYS2_ROOT to an MSYS2 installation with GNU make and NASM")
    endif()
    # FFmpeg must use Visual Studio's link.exe, not the MSYS coreutils command.
    get_filename_component(ffmpeg_msvc_bin "${CMAKE_C_COMPILER}" DIRECTORY)
    set(ffmpeg_shell "${ffmpeg_bash}" -c
        "export PATH=\"$(cygpath -u \"$1\"):/usr/bin:$PATH\" && shift && exec \"$@\""
        ffmpeg "${ffmpeg_msvc_bin}")
    set(ffmpeg_make /usr/bin/make)
    # Let --toolchain=msvc select its Windows target and DLL export tools.
    set(ffmpeg_platform_flags --toolchain=msvc --arch=x86_64
        --extra-cflags=-MT --disable-stripping)
    set(ffmpeg_origin "")
elseif(APPLE OR CMAKE_SYSTEM_NAME STREQUAL "Linux")
    find_program(ffmpeg_bash bash)
    find_program(ffmpeg_make NAMES gmake make)
    if(NOT ffmpeg_bash OR NOT ffmpeg_make)
        message(FATAL_ERROR "FFmpeg requires Bash and GNU make")
    endif()
    set(ffmpeg_shell "${ffmpeg_bash}" -c "exec \"$@\"" ffmpeg)
    if(CMAKE_SYSTEM_PROCESSOR MATCHES "^(x86_64|amd64|AMD64)$")
        find_program(ffmpeg_nasm nasm)
        if(NOT ffmpeg_nasm)
            message(FATAL_ERROR "FFmpeg on x86-64 requires NASM")
        endif()
    endif()
    if(APPLE)
        set(ffmpeg_platform_flags --install-name-dir=@rpath --extra-ldflags=-Wl,-rpath,@loader_path)
        set(ffmpeg_origin "@loader_path")
    else()
        set(ffmpeg_origin "$ORIGIN")
    endif()
else()
    message(FATAL_ERROR "Unsupported FFmpeg host: ${CMAKE_SYSTEM_NAME}")
endif()

set(ffmpeg_flags
    --prefix=../install
    --disable-everything --disable-autodetect --disable-gpl --disable-nonfree
    --disable-programs --disable-doc --disable-debug --disable-avdevice
    --disable-avfilter --disable-swscale --disable-network --enable-shared --disable-static
    --enable-demuxer=aac,ac3,aiff,ape,asf,caf,dts,eac3,flac,matroska,mov,mp3,ogg,tak,tta,wav,wv
    --enable-decoder=aac,aac_latm,ac3,alac,ape,dca,eac3,flac,mp3,opus,tak,tta,vorbis,wavpack,wmalossless,wmapro,wmav1,wmav2,pcm_s16be,pcm_s24be,pcm_s32be,pcm_s16le,pcm_s24le,pcm_s32le,pcm_f32le,pcm_f32be,pcm_f64le,pcm_f64be,pcm_s8,pcm_u8,pcm_mulaw,pcm_alaw
    --enable-parser=aac,ac3,dca,flac,mpegaudio,opus,tak,vorbis
    --enable-protocol=file
    ${ffmpeg_platform_flags})

# Dependencies first, in the same order in which NativeAudio loads them.
set(ffmpeg_targets)
set(ffmpeg_byproducts)
set(ffmpeg_filenames "")
foreach(library_version IN ITEMS avutil:61 swresample:7 avcodec:63 avformat:63)
    string(REPLACE ":" ";" pair "${library_version}")
    list(GET pair 0 library)
    list(GET pair 1 major)
    if(WIN32)
        set(filename "${library}-${major}.dll")
        set(runtime "${ffmpeg_install}/bin/${filename}")
        set(import "${ffmpeg_install}/bin/${library}.lib")
    elseif(APPLE)
        set(filename "lib${library}.${major}.dylib")
        set(runtime "${ffmpeg_install}/lib/${filename}")
    else()
        set(filename "lib${library}.so.${major}")
        set(runtime "${ffmpeg_install}/lib/${filename}")
    endif()
    add_library(ffmpeg_${library} SHARED IMPORTED)
    set_target_properties(ffmpeg_${library} PROPERTIES IMPORTED_LOCATION "${runtime}")
    list(APPEND ffmpeg_targets ffmpeg_${library})
    list(APPEND ffmpeg_byproducts "${runtime}")
    if(WIN32)
        set_target_properties(ffmpeg_${library} PROPERTIES IMPORTED_IMPLIB "${import}")
        list(APPEND ffmpeg_byproducts "${import}")
    endif()
    string(APPEND ffmpeg_filenames "${filename}\n")
    # On Unix make install creates ABI-name symlinks. Package the library bytes
    # under that name: jar resources cannot represent symlinks.
    install(CODE "configure_file(\"${runtime}\" \"\$ENV{DESTDIR}\${CMAKE_INSTALL_PREFIX}/${filename}\" COPYONLY)")
endforeach()

if(POLICY CMP0135)
    cmake_policy(SET CMP0135 NEW)
endif()
ExternalProject_Add(ffmpeg
    URL "https://ffmpeg.org/releases/ffmpeg-${ffmpeg_version}.tar.xz"
    URL_HASH "SHA256=${ffmpeg_sha256}"
    TLS_VERIFY TRUE
    DOWNLOAD_DIR "${ffmpeg_root}/download"
    SOURCE_DIR "${ffmpeg_root}/source"
    BUILD_IN_SOURCE TRUE
    CONFIGURE_COMMAND ${ffmpeg_shell} ./configure ${ffmpeg_flags}
    BUILD_COMMAND ${ffmpeg_shell} "${ffmpeg_make}" -j2 install
    BUILD_BYPRODUCTS ${ffmpeg_byproducts}
    INSTALL_COMMAND "")

file(GENERATE OUTPUT "${ffmpeg_root}/ffmpeg-libraries.txt" CONTENT "${ffmpeg_filenames}")
string(JOIN " " ffmpeg_configure_line ${ffmpeg_flags})
file(GENERATE OUTPUT "${ffmpeg_root}/FFmpeg-build-args.txt" CONTENT
    "FFmpeg ${ffmpeg_version}\nSHA-256 of upstream source: ${ffmpeg_sha256}\n\n./configure ${ffmpeg_configure_line}\nmake -j2 install\n")
install(FILES
    "${ffmpeg_root}/ffmpeg-libraries.txt"
    "${ffmpeg_root}/FFmpeg-build-args.txt"
    "${CMAKE_CURRENT_LIST_DIR}/FFmpeg-NOTICE.txt"
    "${ffmpeg_root}/source/COPYING.LGPLv2.1"
    DESTINATION .)
