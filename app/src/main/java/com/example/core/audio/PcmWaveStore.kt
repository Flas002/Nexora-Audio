package com.example.core.audio

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Streaming RIFF/WAV PCM16 utilities using bounded 64 KB buffers so large multi-hour
 * movie audio tracks never exhaust Android RAM.
 */
object PcmWaveStore {

    private const val STREAM_BUFFER_BYTES = 64 * 1024

    data class WavHeader(
        val sampleRateHz: Int,
        val channelCount: Int,
        val bitsPerSample: Int,
        val audioFormat: Int, // 1 = PCM, 3 = IEEE Float
        val dataOffsetBytes: Long,
        val dataSizeBytes: Long,
    ) {
        val bytesPerFrame: Int get() = channelCount * (bitsPerSample / 8)
        val durationMs: Long
            get() {
                val frameRate = sampleRateHz.toLong() * bytesPerFrame.toLong()
                return if (frameRate > 0) (dataSizeBytes * 1000L) / frameRate else 0L
            }
    }

    fun readWavHeader(file: File): WavHeader? {
        if (!file.exists() || file.length() < 44) return null
        RandomAccessFile(file, "r").use { raf ->
            val riff = ByteArray(12)
            if (raf.read(riff) != 12) return null
            if (String(riff, 0, 4) != "RIFF" || String(riff, 8, 4) != "WAVE") return null

            var sampleRate = 0
            var channels = 0
            var bits = 0
            var format = 0
            var dataOffset = -1L
            var dataSize = 0L

            val chunkHeader = ByteArray(8)
            while (raf.filePointer + 8 <= raf.length()) {
                if (raf.read(chunkHeader) != 8) break
                val id = String(chunkHeader, 0, 4)
                val size = ByteBuffer.wrap(chunkHeader, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                val payloadPos = raf.filePointer

                when (id) {
                    "fmt " -> {
                        if (size >= 16) {
                            val fmt = ByteArray(16)
                            raf.readFully(fmt)
                            val bb = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                            format = bb.short.toInt() and 0xFFFF
                            channels = bb.short.toInt() and 0xFFFF
                            sampleRate = bb.int
                            bb.int // byteRate
                            bb.short // blockAlign
                            bits = bb.short.toInt() and 0xFFFF
                        }
                    }
                    "data" -> {
                        dataOffset = payloadPos
                        dataSize = min(size, raf.length() - payloadPos)
                        break
                    }
                }
                val nextPos = payloadPos + size + (size and 1L)
                if (nextPos <= payloadPos || nextPos > raf.length()) break
                raf.seek(nextPos)
            }

            if (dataOffset < 0 || sampleRate <= 0 || channels <= 0 || bits <= 0) return null
            return WavHeader(sampleRate, channels, bits, format, dataOffset, dataSize)
        }
    }

    /**
     * Writes a standard 44-byte RIFF PCM16 WAV header with the known [dataSizeBytes].
     */
    fun writeWavHeader(
        out: OutputStream,
        sampleRateHz: Int,
        channelCount: Int,
        dataSizeBytes: Long,
        bitsPerSample: Int = 16,
    ) {
        val bytesPerSample = bitsPerSample / 8
        val blockAlign = channelCount * bytesPerSample
        val byteRate = sampleRateHz * blockAlign
        val totalDataLen = (dataSizeBytes + 36L).coerceAtMost(0xFFFFFFFFL).toInt()
        val clampedDataSize = dataSizeBytes.coerceAtMost(0xFFFFFFFFL).toInt()

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(totalDataLen)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM chunk size
        header.putShort(1) // AudioFormat = PCM
        header.putShort(channelCount.toShort())
        header.putInt(sampleRateHz)
        header.putInt(byteRate)
        header.putShort(blockAlign.toShort())
        header.putShort(bitsPerSample.toShort())
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(clampedDataSize)
        out.write(header.array())
    }

    /**
     * Streams [sourcePcmFile] (raw interleaved PCM16 LE) into a valid WAV file with
     * exact sample-accurate [delayMs] applied:
     * - positive [delayMs]: prepends silence frames (delays audio)
     * - negative [delayMs]: trims leading frames (advances audio)
     */
    fun writeDelayedWav(
        sourcePcmFile: File,
        destStream: OutputStream,
        sampleRateHz: Int,
        channelCount: Int,
        delayMs: Long,
        onProgress: (Float) -> Unit = {},
    ): Long {
        val bytesPerFrame = max(1, channelCount * 2)
        val srcBytes = sourcePcmFile.length()
        val offsetFrames = ((delayMs * sampleRateHz) / 1000.0).toLong()
        val delayBytes = abs(offsetFrames) * bytesPerFrame

        val outputDataBytes = if (delayMs >= 0L) {
            srcBytes + delayBytes
        } else {
            max(0L, srcBytes - delayBytes)
        }

        val bufferedOut = BufferedOutputStream(destStream, STREAM_BUFFER_BYTES)
        writeWavHeader(bufferedOut, sampleRateHz, channelCount, outputDataBytes, 16)

        val buf = ByteArray(STREAM_BUFFER_BYTES)
        var written = 0L

        if (delayMs > 0L) {
            var remainingSilence = delayBytes
            while (remainingSilence > 0L) {
                val chunk = min(remainingSilence, buf.size.toLong()).toInt()
                bufferedOut.write(buf, 0, chunk)
                remainingSilence -= chunk
                written += chunk
                if (outputDataBytes > 0) onProgress((written.toFloat() / outputDataBytes).coerceIn(0f, 1f))
            }
        }

        BufferedInputStream(FileInputStream(sourcePcmFile), STREAM_BUFFER_BYTES).use { input ->
            if (delayMs < 0L) {
                var toSkip = min(delayBytes, srcBytes)
                while (toSkip > 0L) {
                    val skipped = input.skip(toSkip)
                    if (skipped <= 0L) {
                        val read = input.read(buf, 0, min(toSkip, buf.size.toLong()).toInt())
                        if (read <= 0) break
                        toSkip -= read
                    } else {
                        toSkip -= skipped
                    }
                }
            }

            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                bufferedOut.write(buf, 0, read)
                written += read
                if (outputDataBytes > 0) onProgress((written.toFloat() / outputDataBytes).coerceIn(0f, 1f))
            }
        }
        bufferedOut.flush()
        return written + 44L
    }

    /**
     * Reads raw PCM16 frames from [wavFile] inside `[startMs, endMs]` and returns
     * normalized mono FloatArray at [sampleRateHz] without reading the entire file.
     */
    fun readWavWindowMono(
        wavFile: File,
        header: WavHeader,
        startMs: Long,
        durationMs: Long,
    ): FloatArray {
        val startFrame = ((startMs * header.sampleRateHz) / 1000L).coerceAtLeast(0L)
        val totalFrames = header.dataSizeBytes / header.bytesPerFrame
        if (startFrame >= totalFrames) return FloatArray(0)
        val wantedFrames = ((durationMs * header.sampleRateHz) / 1000L).coerceAtLeast(1L)
        val readFrames = min(wantedFrames, totalFrames - startFrame).toInt()
        val byteLen = readFrames * header.bytesPerFrame
        val byteOffset = header.dataOffsetBytes + startFrame * header.bytesPerFrame

        val bytes = ByteArray(byteLen)
        RandomAccessFile(wavFile, "r").use { raf ->
            raf.seek(byteOffset)
            var readTotal = 0
            while (readTotal < byteLen) {
                val n = raf.read(bytes, readTotal, byteLen - readTotal)
                if (n <= 0) break
                readTotal += n
            }
        }

        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = FloatArray(readFrames)
        val ch = header.channelCount

        when (header.bitsPerSample) {
            16 -> {
                val scale = 1f / 32768f
                for (f in 0 until readFrames) {
                    var sum = 0f
                    for (c in 0 until ch) {
                        if (bb.remaining() >= 2) sum += bb.short
                    }
                    out[f] = (sum / ch) * scale
                }
            }
            24 -> {
                val scale = 1f / 8388608f
                for (f in 0 until readFrames) {
                    var sum = 0f
                    for (c in 0 until ch) {
                        if (bb.remaining() >= 3) {
                            val b0 = bb.get().toInt() and 0xFF
                            val b1 = bb.get().toInt() and 0xFF
                            val b2 = bb.get().toInt()
                            val sample = (b2 shl 16) or (b1 shl 8) or b0
                            sum += sample
                        }
                    }
                    out[f] = (sum / ch) * scale
                }
            }
            32 -> {
                for (f in 0 until readFrames) {
                    var sum = 0f
                    for (c in 0 until ch) {
                        if (bb.remaining() >= 4) {
                            sum += if (header.audioFormat == 3) bb.float else (bb.int / 2147483648f)
                        }
                    }
                    out[f] = sum / ch
                }
            }
            else -> {
                // 8-bit unsigned PCM fallback
                for (f in 0 until readFrames) {
                    var sum = 0f
                    for (c in 0 until ch) {
                        if (bb.remaining() >= 1) sum += ((bb.get().toInt() and 0xFF) - 128) / 128f
                    }
                    out[f] = sum / ch
                }
            }
        }
        return out
    }

    /**
     * Writes raw mono/stereo PCM16 LE bytes to a temp file from an arbitrary InputStream.
     */
    fun copyStreamToTempFile(input: InputStream, destFile: File): Long {
        val buf = ByteArray(STREAM_BUFFER_BYTES)
        var total = 0L
        FileOutputStream(destFile).use { out ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                total += n
            }
        }
        return total
    }

    fun writeFloatArrayAsPcm16(samples: FloatArray, destFile: File) {
        FileOutputStream(destFile).use { raw ->
            val out = BufferedOutputStream(raw, STREAM_BUFFER_BYTES)
            val bb = ByteBuffer.allocate(2 * 1024).order(ByteOrder.LITTLE_ENDIAN)
            var i = 0
            while (i < samples.size) {
                bb.clear()
                val end = min(samples.size, i + 1024)
                while (i < end) {
                    val s = (samples[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                    bb.putShort(s)
                    i++
                }
                out.write(bb.array(), 0, bb.position())
            }
            out.flush()
        }
    }
}
