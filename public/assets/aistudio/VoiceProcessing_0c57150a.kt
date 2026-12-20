package com.example.sip

import kotlin.math.sqrt

/**
 * Cleans and levels the microphone signal before it is encoded.
 * 8 kHz mono, 20 ms frames, processed in place. Use one instance per call.
 * Medium-volume speech is lifted to a healthy level; background noise is not boosted.
 */
class TxVoiceProcessor {
    companion object {
        const val TARGET_RMS = 3500f   // desired speech level (about -20 dBFS)
        const val MIN_GAIN = 1.0f
        const val MAX_GAIN = 4.0f      // never boost more than this
        const val IDLE_GAIN = 1.5f     // gain used while nobody is speaking
        const val SPEECH_RMS = 250f    // frames quieter than this are treated as background
        const val HPF_R = 0.93f        // removes rumble below about 100 Hz
    }

    private var prevX = 0f
    private var prevY = 0f
    private var gain = IDLE_GAIN
    private var tmp = FloatArray(0)

    fun process(buf: ShortArray, n: Int) {
        if (n <= 0) return
        if (tmp.size < n) tmp = FloatArray(n)
        var sumSq = 0.0
        for (i in 0 until n) {
            val x = buf[i].toFloat()
            val y = x - prevX + HPF_R * prevY
            prevX = x
            prevY = y
            tmp[i] = y
            sumSq += (y * y).toDouble()
        }
        val rms = sqrt(sumSq / n).toFloat()

        val startGain = gain
        if (rms >= SPEECH_RMS) {
            val target = (TARGET_RMS / rms).coerceIn(MIN_GAIN, MAX_GAIN)
            gain += (target - gain) * (if (target < gain) 0.5f else 0.08f)  // fast down, slow up
        } else {
            gain += (IDLE_GAIN - gain) * 0.03f
        }

        for (i in 0 until n) {
            val g = startGain + (gain - startGain) * (i + 1) / n
            buf[i] = softLimit(tmp[i] * g)
        }
    }

    private fun softLimit(v: Float): Short {
        val a = kotlin.math.abs(v)
        val out = if (a > 20000f) {
            val limited = 20000f + (a - 20000f) / (1f + (a - 20000f) / 12000f)
            if (v < 0f) -limited else limited
        } else v
        return out.toInt().coerceIn(-32768, 32767).toShort()
    }
}

/**
 * Gently lowers the level of the far end's steady background hiss during pauses.
 * Speech passes through unchanged. 8 kHz mono, in place, one instance per leg or call.
 */
class RxHissGate {
    companion object {
        const val GATE_RMS = 60f       // frames quieter than this count as hiss
        const val CLOSED_GAIN = 0.4f   // how much hiss is lowered
    }

    private var gain = 1f

    fun process(buf: ShortArray, n: Int) {
        if (n <= 0) return
        var sumSq = 0.0
        for (i in 0 until n) {
            val x = buf[i].toDouble()
            sumSq += x * x
        }
        val rms = sqrt(sumSq / n).toFloat()
        val target = if (rms < GATE_RMS) CLOSED_GAIN else 1f
        val startGain = gain
        gain += (target - gain) * (if (target > gain) 0.6f else 0.15f)  // open fast, close slowly
        for (i in 0 until n) {
            val g = startGain + (gain - startGain) * (i + 1) / n
            buf[i] = (buf[i] * g).toInt().coerceIn(-32768, 32767).toShort()
        }
    }
}
