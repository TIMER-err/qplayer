cmake_minimum_required(VERSION 3.16)
project(qplayeraudio C)

find_package(JNI REQUIRED)

# qplayer_audio.c carries the miniaudio implementation; upstream's stock
# miniaudio.c translation unit is not vendored.
add_library(qplayeraudio SHARED
    qplayer_audio.c
    miniaudio/stb_vorbis.c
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

# Only the loadable library goes into the jar resources, not import libraries.
install(FILES $<TARGET_FILE:qplayeraudio> DESTINATION .)
