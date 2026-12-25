cmake_minimum_required(VERSION 3.22.1)
project(nexora_ffmpeg LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Optional custom ARM64 FFmpeg prebuilt directory:
# Pass -DFFMPEG_PREBUILT_DIR=/path/to/ffmpeg-android-arm64 when building native FFmpeg support.
option(ENABLE_FFMPEG "Link prebuilt libav* ARM64 FFmpeg libraries" OFF)

add_library(nexora_ffmpeg SHARED
    dsp_bridge.cpp
)

find_library(log-lib log)

if(ENABLE_FFMPEG AND DEFINED FFMPEG_PREBUILT_DIR AND EXISTS "${FFMPEG_PREBUILT_DIR}/include")
    message(STATUS "Linking custom FFmpeg prebuilts from ${FFMPEG_PREBUILT_DIR}")
    target_compile_definitions(nexora_ffmpeg PRIVATE NEXORA_HAS_FFMPEG=1)
    target_include_directories(nexora_ffmpeg PRIVATE "${FFMPEG_PREBUILT_DIR}/include")

    foreach(lib avformat avcodec avutil swresample)
        add_library(${lib} SHARED IMPORTED)
        set_target_properties(${lib} PROPERTIES
            IMPORTED_LOCATION "${FFMPEG_PREBUILT_DIR}/lib/lib${lib}.so"
        )
    endforeach()

    target_link_libraries(nexora_ffmpeg
        avformat
        avcodec
        swresample
        avutil
        ${log-lib}
    )
else()
    message(STATUS "Building nexora_ffmpeg DSP bridge without FFmpeg prebuilts")
    target_link_libraries(nexora_ffmpeg
        ${log-lib}
    )
endif()
