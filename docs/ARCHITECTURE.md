# Architecture — NEXORA AUDIO SYNC

## Module Layout

| Package | Responsibility |
|---|---|
| `core/model` | Immutable domain models (`SyncAnalysisResult`, `SegmentMatchResult`, `MediaFileInfo`, `AudioTrackInfo`, `ExportMode`, `CodecSupportInfo`). |
| `core/dsp` | Pure Kotlin math: `FftProcessor` (Radix-2 Cooley-Tukey), `CrossCorrelator` (NCC & GCC-PHAT), `AudioFingerprinter` (constellation hashing), `AudioResampler` (ITU-R BS.775 downmix + anti-aliased resample + onset envelope), `OffsetEstimator` (MAD outlier rejection + Theil-Sen drift regression). |
| `core/audio` | `AndroidMediaEngine` (SAF inspection, windowed decoding, AAC encode, video stream-copy MP4 mux), `PcmWaveStore` (streaming RIFF WAV reader/writer & delay shifter), `SyncPreviewPlayer` (`AudioTrack` A/B preview). |
| `core/ffmpeg` | `CodecCapabilityRegistry` (live `MediaCodecList` probe) and `FfmpegNativeBridge` (JNI stub for optional custom ARM64 FFmpeg). |
| `core/sync` | `AudioSyncEngine` orchestrating multi-segment streaming windows with cancellation and live progress. |
| `core/service` | `SyncProcessingService` (`foregroundServiceType="dataSync"`) for long background processing notifications. |
| `data/database` | Room database (`NexoraDatabase`, `SyncHistoryEntity`, `SyncHistoryDao`). |
| `data/repository` | `SyncHistoryRepository` and DataStore-backed `UserPreferencesRepository`. |
| `ui/` | Jetpack Compose + Material 3 UI (`NexoraViewModel`, `StudioComponents`, 11 screens, adaptive `NavigationBar`/`NavigationRail`). |
| `native/` | CMake + C++ JNI scaffolding ready for custom ARM64 FFmpeg (`libavformat`, `libavcodec`, `libavutil`, `libswresample`) + native FFT. |

## Memory Safety Strategy

Full movie audio tracks are **never** loaded into RAM:
1. Analysis seeks directly to bounded time windows (20–30 seconds each) via `MediaExtractor.seekTo()`.
2. Each window is downmixed and resampled immediately to 8 kHz mono `FloatArray` (~800 KB per window).
3. Export streams decoded audio into a temporary raw PCM16 file on disk and writes delayed output using fixed 64 KB buffers.
4. All temporary files live inside `cacheDir/nexora_temp` and are deleted automatically in `finally` blocks on completion, error, or cancellation.
