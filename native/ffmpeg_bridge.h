#pragma once

#include <jni.h>
#include <string>

#ifdef NEXORA_HAS_FFMPEG
extern "C" {
#include <libavutil/avutil.h>
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libswresample/swresample.h>
}
#endif

namespace nexora {

/**
 * Computes the real iterative Radix-2 FFT in-place for double-precision audio vectors.
 * Mirrors com.example.core.dsp.FftProcessor for ARM64 native acceleration.
 */
void radix2Fft(double* real, double* imag, int n, bool inverse);

} // namespace nexora
