cmake_minimum_required(VERSION 3.16)
project(qplayeraudio C)

find_package(JNI REQUIRED)

if(NOT EXISTS "${CMAKE_CURRENT_SOURCE_DIR}/miniaudio/miniaudio.h")
    message(FATAL_ERROR "miniaudio submodule missing; run git submodule update --init from the repository root")
endif()

# qplayer_audio.c compiles miniaudio with QPlayer's device-only configuration.
add_library(qplayeraudio SHARED
    qplayer_audio.c
    miniaudio/extras/stb_vorbis.c
)
target_include_directories(qplayeraudio PRIVATE ${CMAKE_CURRENT_SOURCE_DIR} ${JNI_INCLUDE_DIRS})
set_target_properties(qplayeraudio PROPERTIES C_STANDARD 99 C_VISIBILITY_PRESET hidden)

if(APPLE)
    target_link_libraries(qplayeraudio PRIVATE
        "-framework CoreFoundation" "-framework CoreAudio" "-framework AudioToolbox")
elseif(UNIX)
    # Linux backends (PulseAudio, ALSA, JACK) are dlopen-ed at run time.
    target_link_libraries(qplayeraudio PRIVATE dl pthread m)
endif()
if(MSVC)
    target_compile_options(qplayeraudio PRIVATE /W3)
    set_property(TARGET qplayeraudio PROPERTY MSVC_RUNTIME_LIBRARY "MultiThreaded")
else()
    target_compile_options(qplayeraudio PRIVATE -O2 -Wall -Wno-unused-function -Wno-unused-variable)
endif()

# Keep local decoding in a separate JNI library. The device and streaming
# decoders can load qplayeraudio without loading any FFmpeg libraries.
include(FFmpeg.cmake)
add_library(qplayerffmpeg SHARED ffmpeg_pcm.c)
add_dependencies(qplayerffmpeg ffmpeg)
target_include_directories(qplayerffmpeg PRIVATE ${JNI_INCLUDE_DIRS} "${ffmpeg_install}/include")
target_link_libraries(qplayerffmpeg PRIVATE ${ffmpeg_targets})
set_target_properties(qplayerffmpeg PROPERTIES
    C_STANDARD 99 C_VISIBILITY_PRESET hidden INSTALL_RPATH "${ffmpeg_origin}")
if(MSVC)
    set_property(TARGET qplayerffmpeg PROPERTY MSVC_RUNTIME_LIBRARY "MultiThreaded")
endif()

# Package runtime libraries only. Put the FFmpeg loader beside its dependencies.
install(FILES $<TARGET_FILE:qplayeraudio> DESTINATION .)
install(TARGETS qplayerffmpeg RUNTIME DESTINATION . LIBRARY DESTINATION .)
