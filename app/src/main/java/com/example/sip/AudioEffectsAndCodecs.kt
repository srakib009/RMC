package com.example.sip

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AudioEffectsStatus(
    val aecActive: Boolean = false,
    val nsActive: Boolean = false,
    val agcActive: Boolean = false,
    val report: String = ""
)

class VoiceEffectsManager {
    companion object {
        // The VOICE_COMMUNICATION source already applies the device's own tuned processing on most phones.
        // AEC and NS are attached when available. AGC is OFF by default: on top of the platform processing it
        // tends to pump up the noise floor (audible as hiss). Flip to true only for A/B testing.
        const val ENABLE_AEC = true
        const val ENABLE_NS = true
        const val ENABLE_AGC = false
    }

    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var agc: AutomaticGainControl? = null

    fun attachToSession(audioSessionId: Int): AudioEffectsStatus {
        release()
        var aecOn = false
        var nsOn = false
        var agcOn = false
        val aecAvail = runCatching { AcousticEchoCanceler.isAvailable() }.getOrDefault(false)
        val nsAvail = runCatching { NoiseSuppressor.isAvailable() }.getOrDefault(false)
        val agcAvail = runCatching { AutomaticGainControl.isAvailable() }.getOrDefault(false)

        if (ENABLE_AEC && aecAvail) runCatching {
            aec = AcousticEchoCanceler.create(audioSessionId)?.apply {
                enabled = true
                aecOn = enabled
            }
        }
        if (ENABLE_NS && nsAvail) runCatching {
            ns = NoiseSuppressor.create(audioSessionId)?.apply {
                enabled = true
                nsOn = enabled
            }
        }
        if (ENABLE_AGC && agcAvail) runCatching {
            agc = AutomaticGainControl.create(audioSessionId)?.apply {
                enabled = true
                agcOn = enabled
            }
        }
        val report = "Audio effects: AEC avail=$aecAvail on=$aecOn, NS avail=$nsAvail on=$nsOn, " +
            "AGC avail=$agcAvail on=$agcOn"
        return AudioEffectsStatus(aecActive = aecOn, nsActive = nsOn, agcActive = agcOn, report = report)
    }

    fun release() {
        runCatching { aec?.release() }
        runCatching { ns?.release() }
        runCatching { agc?.release() }
        aec = null
        ns = null
        agc = null
    }
}

/**
 * Software Opus codec bridge using Android MediaCodec (API 29+) with RFC 7845 OpusHead CSD.
 * Gracefully reports availability so callers can negotiate Opus HD or fall back to G.711.
 */
object OpusCodecAvailability {
    val isSupported: Boolean by lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@lazy false
        runCatching {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            val hasEnc = list.codecInfos.any { it.isEncoder && MediaFormat.MIMETYPE_AUDIO_OPUS in it.supportedTypes }
            val hasDec = list.codecInfos.any { !it.isEncoder && MediaFormat.MIMETYPE_AUDIO_OPUS in it.supportedTypes }
            hasEnc && hasDec
        }.getOrDefault(false)
    }
}

class OpusStreamCodec {
    private var encoder: MediaCodec? = null
    private var decoder: MediaCodec? = null
    private var started = false

    fun start(): Boolean {
        if (!OpusCodecAvailability.isSupported) return false
        return runCatching {
            val encFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, 48000, 1).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, 24000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 4096)
            }
            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
            enc.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()

            val opusHead = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("OpusHead".toByteArray(Charsets.US_ASCII))
                put(1.toByte()) // version
                put(1.toByte()) // channels
                putShort(312.toShort()) // pre-skip
                putInt(48000) // sample rate
                putShort(0.toShort()) // gain
                put(0.toByte()) // mapping family
            }.array()

            val decFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, 48000, 1).apply {
                setByteBuffer("csd-0", ByteBuffer.wrap(opusHead))
                setByteBuffer("csd-1", ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(6500000L).apply { flip() })   // codec delay: 312 samples = 6.5 ms
                setByteBuffer("csd-2", ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(80000000L).apply { flip() }) // seek pre-roll 80 ms
            }
            val dec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
            dec.configure(decFormat, null, null, 0)
            dec.start()

            encoder = enc
            decoder = dec
            started = true
            true
        }.getOrElse {
            stop()
            false
        }
    }

    fun encode8kToOpus(pcm8k: ShortArray, count: Int): ByteArray? {
        val enc = encoder ?: return null
        if (!started) return null
        return runCatching {
            val pcm48k = AudioResampler.upsample8kTo48k(pcm8k, count)
            val inIdx = enc.dequeueInputBuffer(4000)
            if (inIdx >= 0) {
                val inBuf = enc.getInputBuffer(inIdx) ?: return null
                inBuf.clear()
                inBuf.order(ByteOrder.LITTLE_ENDIAN)
                for (s in pcm48k) inBuf.putShort(s)
                enc.queueInputBuffer(inIdx, 0, pcm48k.size * 2, System.nanoTime() / 1000L, 0)
            }
            val info = MediaCodec.BufferInfo()
            var outIdx = enc.dequeueOutputBuffer(info, 4000)
            // Never put the encoder's codec-config (OpusHead) blob on the wire as an RTP payload.
            if (outIdx >= 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                enc.releaseOutputBuffer(outIdx, false)
                outIdx = enc.dequeueOutputBuffer(info, 4000)
            }
            if (outIdx >= 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                val outBuf = enc.getOutputBuffer(outIdx)
                val outBytes = if (outBuf != null && info.size > 0) {
                    ByteArray(info.size).also {
                        outBuf.position(info.offset)
                        outBuf.get(it)
                    }
                } else null
                enc.releaseOutputBuffer(outIdx, false)
                outBytes
            } else null
        }.getOrNull()
    }

    fun decodeOpusTo8k(opusPacket: ByteArray, offset: Int, length: Int): ShortArray? {
        val dec = decoder ?: return null
        if (!started) return null
        return runCatching {
            val inIdx = dec.dequeueInputBuffer(4000)
            if (inIdx >= 0) {
                val inBuf = dec.getInputBuffer(inIdx) ?: return null
                inBuf.clear()
                inBuf.put(opusPacket, offset, length)
                dec.queueInputBuffer(inIdx, 0, length, System.nanoTime() / 1000L, 0)
            }
            val info = MediaCodec.BufferInfo()
            val outIdx = dec.dequeueOutputBuffer(info, 4000)
            if (outIdx >= 0) {
                val outBuf = dec.getOutputBuffer(outIdx)
                val pcm8k = if (outBuf != null && info.size > 0) {
                    outBuf.position(info.offset)
                    outBuf.order(ByteOrder.LITTLE_ENDIAN)
                    val shortCount = info.size / 2
                    val pcm48k = ShortArray(shortCount) { outBuf.short }
                    AudioResampler.downsample48kTo8k(pcm48k)
                } else null
                dec.releaseOutputBuffer(outIdx, false)
                pcm8k
            } else null
        }.getOrNull()
    }

    fun stop() {
        started = false
        runCatching { encoder?.stop() }
        runCatching { encoder?.release() }
        runCatching { decoder?.stop() }
        runCatching { decoder?.release() }
        encoder = null
        decoder = null
    }
}

/** Shared 63-tap windowed-sinc low-pass (fc 3.8 kHz @ 16 kHz): flat to 3.4 kHz, -43 dB at 4.2 kHz. */
internal object Fir16kTaps {
    const val N = 63
    val h: FloatArray by lazy {
        val fc = 3800.0 / 16000.0
        val t = DoubleArray(N) { n ->
            val m = n - (N - 1) / 2.0
            val sinc = if (m == 0.0) 2.0 * fc else Math.sin(2.0 * Math.PI * fc * m) / (Math.PI * m)
            val w = 0.54 - 0.46 * Math.cos(2.0 * Math.PI * n / (N - 1))
            sinc * w
        }
        val sum = t.sum()
        FloatArray(N) { (t[it] / sum).toFloat() }
    }
}

/** 16 kHz -> 8 kHz with proper anti-alias filtering. Stateful: one instance per stream. 2*out.size in -> out.size out. */
class FirDecimator2 {
    private val n = Fir16kTaps.N
    private val h = Fir16kTaps.h
    private val hist = FloatArray(n - 1)
    private var ext = FloatArray(0)

    fun process(input: ShortArray, output: ShortArray) {
        val outCount = output.size
        val inCount = outCount * 2
        if (ext.size != hist.size + inCount) ext = FloatArray(hist.size + inCount)
        System.arraycopy(hist, 0, ext, 0, hist.size)
        for (i in 0 until inCount) ext[hist.size + i] = input[i].toFloat()
        for (i in 0 until outCount) {
            val base = 2 * i + n - 1
            var acc = 0f
            for (k in 0 until n) acc += h[k] * ext[base - k]
            output[i] = acc.toInt().coerceIn(-32768, 32767).toShort()
        }
        System.arraycopy(ext, inCount, hist, 0, hist.size)
    }
}

/** 8 kHz -> 16 kHz (polyphase, gain 2). Stateful: one instance per stream. input.size in -> 2*input.size out. */
class FirInterpolator2 {
    private val n = Fir16kTaps.N
    private val h = Fir16kTaps.h
    private val m = (n + 1) / 2
    private val hist = FloatArray(m - 1)
    private var ext = FloatArray(0)

    fun process(input: ShortArray, output: ShortArray) {
        val inCount = input.size
        if (ext.size != hist.size + inCount) ext = FloatArray(hist.size + inCount)
        System.arraycopy(hist, 0, ext, 0, hist.size)
        for (i in 0 until inCount) ext[hist.size + i] = input[i].toFloat()
        for (i in 0 until inCount) {
            val base = i + m - 1
            var even = 0f
            var odd = 0f
            for (j in 0 until m) {
                even += h[2 * j] * ext[base - j]
                if (2 * j + 1 < n) odd += h[2 * j + 1] * ext[base - j]
            }
            output[2 * i] = (2f * even).toInt().coerceIn(-32768, 32767).toShort()
            output[2 * i + 1] = (2f * odd).toInt().coerceIn(-32768, 32767).toShort()
        }
        System.arraycopy(ext, inCount, hist, 0, hist.size)
    }
}

object AudioResampler {
    fun upsample8kTo48k(pcm8k: ShortArray, count: Int): ShortArray {
        if (count <= 0) return ShortArray(0)
        val out = ShortArray(count * 6)
        for (i in 0 until count) {
            val cur = pcm8k[i].toInt()
            val next = if (i + 1 < count) pcm8k[i + 1].toInt() else cur
            for (step in 0 until 6) {
                val interpolated = cur + ((next - cur) * step) / 6
                out[i * 6 + step] = interpolated.toShort()
            }
        }
        return out
    }

    fun downsample48kTo8k(pcm48k: ShortArray): ShortArray {
        val outCount = pcm48k.size / 6
        if (outCount <= 0) return ShortArray(0)
        return ShortArray(outCount) { i ->
            var sum = 0
            val base = i * 6
            for (j in 0 until 6) {
                sum += pcm48k[base + j]
            }
            (sum / 6).toShort()
        }
    }

    fun mixClamp(a: ShortArray, b: ShortArray): ShortArray {
        val len = maxOf(a.size, b.size)
        return ShortArray(len) { idx ->
            val va = if (idx < a.size) a[idx].toInt() else 0
            val vb = if (idx < b.size) b[idx].toInt() else 0
            (va + vb).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }
}

/**
 * Real-time dual-sided PCM WAV call recorder saved to private app storage.
 */
class WavCallRecorder(private val context: Context) {
    private val lock = Any()
    private var raf: RandomAccessFile? = null
    private var outputFile: File? = null
    private var dataBytesWritten: Int = 0
    private var framesSinceHeader: Int = 0
    private var startedAtMs: Long = 0L
    private var peerName: String = ""
    private var peerUri: String = ""

    /** Human-readable reason of the last failed start(), for the SIP trace console. */
    @Volatile
    var lastError: String = ""
        private set

    val isRecording: Boolean
        get() = synchronized(lock) { raf != null }

    val bytesWritten: Int
        get() = synchronized(lock) { dataBytesWritten }

    private fun buildHeader(dataBytes: Int): ByteArray {
        val sampleRate = 8000
        val channels = 1
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * bitsPerSample / 8
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataBytes)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1.toShort()) // PCM format
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * bitsPerSample / 8).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes)
        }.array()
    }

    /** Rewrites the WAV header for the data written so far, so the file stays playable even if the app dies mid-call. */
    private fun refreshHeaderLocked(handle: RandomAccessFile) {
        val end = 44L + dataBytesWritten
        handle.seek(0)
        handle.write(buildHeader(dataBytesWritten))
        handle.seek(end)
        framesSinceHeader = 0
    }

    /**
     * Copies a finished recording into the phone's shared storage so it shows up in file managers:
     * /storage/emulated/0/Recordings/RM Caller/ (Android 12+) or /storage/emulated/0/Music/RM Caller/ (Android 10-11).
     * Uses MediaStore, so no storage permission is needed. Call from a background thread.
     * Returns a human-readable result for the trace console.
     */
    fun exportToPublicStorage(file: File): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return "public copy skipped (needs Android 10+), file stays in app storage"
        }
        return try {
            val relPath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "Recordings/RM Caller" else "Music/RM Caller"
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/x-wav")
                put(MediaStore.Audio.Media.RELATIVE_PATH, relPath)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = resolver.insert(collection, values)
                ?: throw java.io.IOException("MediaStore insert returned null")
            val out = resolver.openOutputStream(uri)
                ?: throw java.io.IOException("cannot open output stream")
            out.use { o -> file.inputStream().use { it.copyTo(o) } }
            values.clear()
            values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "public copy saved to /storage/emulated/0/$relPath/${file.name}"
        } catch (t: Throwable) {
            "public copy failed: ${t.javaClass.simpleName}: ${t.message}"
        }
    }

    fun start(peerName: String, peerUri: String): Boolean {
        synchronized(lock) {
            if (raf != null) return true
            lastError = ""
            return try {
                val dir = File(context.filesDir, "call_recordings")
                if (!dir.exists() && !dir.mkdirs()) {
                    throw java.io.IOException("cannot create ${dir.absolutePath}")
                }
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val safePeer = peerName.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(20).ifBlank { "sip" }
                val file = File(dir, "RM_${safePeer}_$stamp.wav")
                val handle = RandomAccessFile(file, "rw")
                handle.write(buildHeader(0)) // valid (empty) header from the first byte
                raf = handle
                outputFile = file
                dataBytesWritten = 0
                framesSinceHeader = 0
                startedAtMs = System.currentTimeMillis()
                this.peerName = peerName
                this.peerUri = peerUri
                true
            } catch (t: Throwable) {
                lastError = "${t.javaClass.simpleName}: ${t.message}"
                false
            }
        }
    }

    fun writeMixedFrame(nearEndPcm: ShortArray, farEndPcm: ShortArray) {
        synchronized(lock) {
            val handle = raf ?: return
            val frameLen = maxOf(nearEndPcm.size, farEndPcm.size)
            if (frameLen == 0) return
            val bytes = ByteArray(frameLen * 2)
            for (i in 0 until frameLen) {
                val near = if (i < nearEndPcm.size) nearEndPcm[i].toInt() else 0
                val far = if (i < farEndPcm.size) farEndPcm[i].toInt() else 0
                val mixed = (near + far).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                bytes[i * 2] = (mixed and 0xFF).toByte()
                bytes[i * 2 + 1] = ((mixed shr 8) and 0xFF).toByte()
            }
            try {
                handle.write(bytes)
                dataBytesWritten += bytes.size
                framesSinceHeader++
                if (framesSinceHeader >= 50) refreshHeaderLocked(handle) // about once per second
            } catch (t: Throwable) {
                lastError = "write failed: ${t.javaClass.simpleName}: ${t.message}"
            }
        }
    }

    fun stop(): CompletedRecording? {
        synchronized(lock) {
            val handle = raf ?: return null
            val file = outputFile ?: return null
            raf = null
            outputFile = null

            try {
                refreshHeaderLocked(handle)
            } catch (t: Throwable) {
                lastError = "header failed: ${t.javaClass.simpleName}: ${t.message}"
            } finally {
                runCatching { handle.close() }
            }

            val durationSec = (dataBytesWritten / 16000L).coerceAtLeast(
                ((System.currentTimeMillis() - startedAtMs) / 1000L).coerceAtLeast(1L)
            )
            return CompletedRecording(
                filePath = file.absolutePath,
                fileName = file.name,
                peerName = peerName,
                peerUri = peerUri,
                durationSeconds = durationSec,
                fileSizeBytes = file.length(),
                timestampMs = startedAtMs
            )
        }
    }
}
