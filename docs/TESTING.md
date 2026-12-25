# Testing & Accuracy Verification

Automated JVM and Robolectric tests live in `app/src/test/java/com/example/`:

- `SyncEngineAccuracyTest.kt`: Generates broadband speech-like and multi-transient audio signals with **known ground-truth offsets** and asserts real measured error (in ms) from the actual `FftProcessor`, `CrossCorrelator`, `AudioFingerprinter`, `AudioResampler`, `OffsetEstimator`, and `PcmWaveStore` classes.
  - Positive delay (`+1250 ms`)
  - Negative delay (`-840 ms`)
  - Zero delay (`0 ms`)
  - Mixed sample rates (`44.1 kHz` vs `48 kHz`)
  - Multi-channel 5.1 surround downmix (`6ch` → mono)
  - Outlier / edited scene rejection across 5 segments
  - Progressive audio drift detection (`+120 ms/min` linear drift)
  - Uncorrelated noise / insufficient matching material (verifies honest `MANUAL_VERIFICATION_REQUIRED`)
  - Variable sync jump detection
  - Sample-accurate WAV delay-shifter round-trip (positive & negative shifts)
- `NexoraRobolectricTest.kt`: Verifies application resources, Room database insert/read/delete flow, and Compose UI rendering of `NEXORA AUDIO SYNC`.

Run locally with:
```bash
./gradlew :app:testDebugUnitTest
```
