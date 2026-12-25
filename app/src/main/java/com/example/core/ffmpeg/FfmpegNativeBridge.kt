package com.example.core.ffmpeg

/**
 * Optional JNI bridge to a custom-built ARM64 FFmpeg + native C++ DSP library
 * (`libnexora_ffmpeg.so`, see `native/CMakeLists.txt` and `.github/workflows/android-build.yml`).
 *
 * When this APK is compiled without NDK/FFmpeg prebuilts, [isAvailable] is honestly `false`
 * and the application routes decoding, extraction, and muxing through [com.example.core.audio.AndroidMediaEngine].
 */
object FfmpegNativeBridge {

    val isAvailable: Boolean = runCatching {
        System.loadLibrary("nexora_ffmpeg")
        true
    }.getOrDefault(false)

    val engineSummary: String
        get() = when {
            isAvailable -> "Native FFmpeg ARM64 (${nativeGetFfmpegVersion()}) + Native FFT"
            FfmpegKitEngine.isAvailable -> "Android MediaCodec + Bundled FFmpeg ${FfmpegKitEngine.versionShort()} + Radix-2 FFT"
            else -> "Android MediaCodec / MediaExtractor + Kotlin Radix-2 FFT"
        }

    external fun nativeGetFfmpegVersion(): String
}
