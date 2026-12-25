# NEXORA AUDIO SYNC

**Developer:** Nexora  
**Application ID:** `com.nexora.audiosync`  
**Platform:** Android (Jetpack Compose + Material 3, MVVM, Kotlin Coroutines, Room)  
**Processing:** 100% Offline • Zero Cloud Uploads • Zero Broad Storage Permissions

NEXORA AUDIO SYNC is an intelligent offline audio synchronization tool that measures the exact millisecond delay between an original audio/video track and a separately downloaded dubbed audio track (e.g., original English MKV vs. Hindi EAC3 audio).

---

## Core Features

- **Two Reference Modes**
  - **Mode A — Reference Video:** Select MKV, MP4, M4V, MOV, or WebM via Storage Access Framework, inspect all embedded audio tracks, and align against the chosen reference track.
  - **Mode B — Reference Audio:** Compare two standalone audio tracks directly without video.
- **Multi-Method Offline DSP Engine**
  - Iterative Radix-2 Cooley-Tukey FFT cross-correlation & GCC-PHAT whitening
  - Normalized Cross-Correlation (NCC) with sliding prefix-sum energy windowing
  - Onset-energy envelope correlation (resilient across different dialogue languages using shared M&E stems)
  - Audalign-inspired spectral constellation fingerprinting `(f1, f2, dt)` delta-time voting
  - Multi-segment sampling (beginning, middle, end) with MAD outlier rejection and Theil-Sen progressive drift regression
- **Delay Convention**
  - **Positive (`+ms`)**: Delay target audio (e.g., target is ahead of reference)
  - **Negative (`-ms`)**: Advance target audio (e.g., target is behind reference)
- **Honest Confidence Classification**
  - `HIGH`, `MEDIUM`, `LOW`, or `MANUAL VERIFICATION REQUIRED` — never fabricates accuracy percentages.
- **Fine Tune & Live A/B Audio Preview**
  - Precision slider, numeric ms input, `±1 / ±5 / ±10 / ±50 / ±100 ms` nudge buttons, Reset, and live `AudioTrack` Before/After preview.
- **Export & Muxing**
  - **Export Corrected Audio:** Lossless sample-accurate WAV PCM16 or AAC-LC M4A encoding.
  - **Mux into Video (MP4):** Zero-loss video stream copy + original audio copy (when MP4-compatible) + delayed dubbed track with ISO 639-2 language tag. Original files are never overwritten.
- **11 Complete Screens**
  - Splash, Home, Reference Selection, Audio Track Selection, Analysis, Sync Results, Fine Tune, Export, History (Room), Settings & Live Codec Diagnostics, About.

---

## Building from Source

```bash
# Run DSP accuracy & Robolectric tests
./gradlew :app:testDebugUnitTest

# Build Debug APK
./gradlew :app:assembleDebug
```

### Optional Custom ARM64 FFmpeg Native Build

This repository includes ready-to-build NDK scaffolding in `native/`:
- `native/CMakeLists.txt`
- `native/ffmpeg_bridge.h`
- `native/dsp_bridge.cpp`

We do **not** depend on retired FFmpegKit. Without prebuilt `libav*` binaries, the app cleanly runs on Android's native `MediaExtractor` + `MediaCodec` + `MediaMuxer` backend and honestly reports per-device codec support via `MediaCodecList`. See [`docs/SUPPORTED_FORMATS.md`](docs/SUPPORTED_FORMATS.md) and [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for details.

---

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Supported Formats & Codecs](docs/SUPPORTED_FORMATS.md)
- [Testing & Accuracy Report](docs/TESTING.md)
- [Third-Party License Notices](docs/THIRD_PARTY_NOTICES.md)
