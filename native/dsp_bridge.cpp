#include "ffmpeg_bridge.h"

#include <cmath>
#include <vector>

namespace nexora {

static constexpr double kPi = 3.14159265358979323846;

void radix2Fft(double* real, double* imag, int n, bool inverse) {
    if (n <= 1) return;

    // Bit-reversal permutation
    int j = 0;
    for (int i = 1; i < n; ++i) {
        int bit = n >> 1;
        while ((j & bit) != 0) {
            j ^= bit;
            bit >>= 1;
        }
        j ^= bit;
        if (i < j) {
            std::swap(real[i], real[j]);
            std::swap(imag[i], imag[j]);
        }
    }

    const double sign = inverse ? 1.0 : -1.0;
    for (int len = 2; len <= n; len <<= 1) {
        const int half = len >> 1;
        const double angle = sign * (2.0 * kPi / len);
        const double wLenReal = std::cos(angle);
        const double wLenImag = std::sin(angle);

        for (int i = 0; i < n; i += len) {
            double wReal = 1.0;
            double wImag = 0.0;
            for (int k = 0; k < half; ++k) {
                const int idx1 = i + k;
                const int idx2 = idx1 + half;
                const double uReal = real[idx1];
                const double uImag = imag[idx1];
                const double vReal = real[idx2] * wReal - imag[idx2] * wImag;
                const double vImag = real[idx2] * wImag + imag[idx2] * wReal;

                real[idx1] = uReal + vReal;
                imag[idx1] = uImag + vImag;
                real[idx2] = uReal - vReal;
                imag[idx2] = uImag - vImag;

                const double nextWReal = wReal * wLenReal - wImag * wLenImag;
                const double nextWImag = wReal * wLenImag + wImag * wLenReal;
                wReal = nextWReal;
                wImag = nextWImag;
            }
        }
    }

    if (inverse) {
        const double invN = 1.0 / n;
        for (int i = 0; i < n; ++i) {
            real[i] *= invN;
            imag[i] *= invN;
        }
    }
}

} // namespace nexora

extern "C" JNIEXPORT jstring JNICALL
Java_com_example_core_ffmpeg_FfmpegNativeBridge_nativeGetFfmpegVersion(
    JNIEnv* env,
    jobject /* this */) {
#ifdef NEXORA_HAS_FFMPEG
    const std::string ver = std::string("FFmpeg ") + av_version_info();
    return env->NewStringUTF(ver.c_str());
#else
    return env->NewStringUTF("Native DSP Only (no FFmpeg prebuilt)");
#endif
}
