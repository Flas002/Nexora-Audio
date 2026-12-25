# Supported Formats & Codecs

NEXORA AUDIO SYNC probes `android.media.MediaCodecList(ALL_CODECS)` live on the device inside **Settings → Live Engine Diagnostics**. It never advertises an unsupported codec as supported.

## Audio Codecs

| Codec | MIME Type | Stock Android Status | With Custom FFmpeg Build |
|---|---|---|---|
| AAC / M4A | `audio/mp4a-latm` | Supported | Supported |
| MP3 | `audio/mpeg` | Supported | Supported |
| FLAC | `audio/flac` | Supported | Supported |
| Opus | `audio/opus` | Supported | Supported |
| Vorbis | `audio/vorbis` | Supported | Supported |
| WAV / Linear PCM | `audio/raw` | Supported (built-in streaming reader) | Supported |
| EAC3 (Dolby Digital Plus) | `audio/eac3`, `audio/eac3-joc` | Device-dependent (firmware decoder) | Supported |
| AC3 (Dolby Digital) | `audio/ac3` | Device-dependent (firmware decoder) | Supported |
| ALAC | `audio/alac` | Device-dependent | Supported |
| DTS / DTS-HD | `audio/vnd.dts`, `audio/vnd.dts.hd` | Requires FFmpeg build on most devices | Supported (where licensed) |
| Dolby TrueHD | `audio/true-hd` | Requires FFmpeg build on most devices | Supported |
| WMA | `audio/x-ms-wma` | Requires FFmpeg build on most devices | Supported |

## Container Support

| Container | Demux (Analysis) | Export / Mux |
|---|---|---|
| MP4, M4V, MOV | Native (`MediaExtractor`) | Zero-loss video stream copy (`MediaMuxer`) |
| MKV, WebM | Native (`MediaExtractor`, codec dependent) | Output muxes to MP4 (full MKV remux requires FFmpeg) |
| MPEG-TS, M2TS | Device-dependent | Output muxes to MP4 |
| AVI, FLV, VOB, MPEG | Requires custom FFmpeg build | Requires custom FFmpeg build |
| WAV, FLAC, M4A, MP3, OGG | Native / built-in PCM reader | WAV PCM16 lossless or M4A AAC-LC |
