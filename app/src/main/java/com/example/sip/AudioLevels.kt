package com.example.sip

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Live voice levels (0..1) for the call screen meters.
 * Written by the audio loop (one frame every 20 ms), read by the UI.
 * 0 = silence, about 0.5 = quiet speech, about 0.75 = normal speech, 1 = very loud.
 */
object AudioLevels {
    private val _mic = MutableStateFlow(0f)
    private val _speaker = MutableStateFlow(0f)
    val mic: StateFlow<Float> = _mic.asStateFlow()
    val speaker: StateFlow<Float> = _speaker.asStateFlow()

    private var micSmooth = 0f
    private var speakerSmooth = 0f

    // The meters used to push a new value every 20 ms (two state flows x 50/s), which made Compose redraw the
    // call screen about 100 times per second and starved the audio threads. ~12 updates per second look the same.
    private const val PUBLISH_INTERVAL_MS = 80L
    private var lastMicPublishMs = 0L
    private var lastSpeakerPublishMs = 0L

    /** Level of what I am saying (after processing, before sending). */
    fun postMic(buf: ShortArray, n: Int) {
        micSmooth = smooth(micSmooth, levelOf(buf, n))
        val now = SystemClock.uptimeMillis()
        if (now - lastMicPublishMs >= PUBLISH_INTERVAL_MS) {
            lastMicPublishMs = now
            _mic.value = micSmooth
        }
    }

    /** Use while muted so the mic bar falls to zero. */
    fun postMicSilence() {
        micSmooth = smooth(micSmooth, 0f)
        val now = SystemClock.uptimeMillis()
        if (now - lastMicPublishMs >= PUBLISH_INTERVAL_MS) {
            lastMicPublishMs = now
            _mic.value = micSmooth
        }
    }

    /** Level of the other party's voice (what is being played). */
    fun postSpeaker(buf: ShortArray, n: Int) {
        speakerSmooth = smooth(speakerSmooth, levelOf(buf, n))
        val now = SystemClock.uptimeMillis()
        if (now - lastSpeakerPublishMs >= PUBLISH_INTERVAL_MS) {
            lastSpeakerPublishMs = now
            _speaker.value = speakerSmooth
        }
    }

    fun reset() {
        micSmooth = 0f
        speakerSmooth = 0f
        _mic.value = 0f
        _speaker.value = 0f
    }

    private fun levelOf(buf: ShortArray, n: Int): Float {
        val count = minOf(n, buf.size)
        if (count <= 0) return 0f
        var sum = 0.0
        for (i in 0 until count) {
            val x = buf[i].toDouble()
            sum += x * x
        }
        val rms = sqrt(sum / count)
        if (rms < 1.0) return 0f
        val db = 20.0 * log10(rms / 32768.0)
        return ((db + 60.0) / 54.0).coerceIn(0.0, 1.0).toFloat()
    }

    // Rises quickly, falls smoothly, like a real level meter.
    private fun smooth(current: Float, target: Float): Float =
        if (target > current) current + (target - current) * 0.7f
        else current + (target - current) * 0.25f
}
