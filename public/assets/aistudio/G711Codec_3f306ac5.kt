package com.example.sip

/**
 * Pure Kotlin ITU-T G.711 PCMU (u-law) and PCMA (A-law) 8kHz audio codec.
 */
object G711Codec {
    private const val BIAS = 0x84
    private const val CLIP = 32635

    private val ulawToPcmTable = ShortArray(256) { index ->
        val uVal = index xor 0xFF
        val sign = uVal and 0x80
        val exponent = (uVal and 0x70) shr 4
        val mantissa = uVal and 0x0F
        var sample = ((mantissa shl 3) + BIAS) shl exponent
        sample -= BIAS
        if (sign != 0) (-sample).toShort() else sample.toShort()
    }

    private val alawToPcmTable = ShortArray(256) { index ->
        val aVal = index xor 0x55
        val sign = aVal and 0x80
        val exponent = (aVal and 0x70) shr 4
        var sample = (aVal and 0x0F) shl 4
        if (exponent == 0) {
            sample += 8
        } else {
            // ITU-T G.711 A-law: the +8 rounding bias must be applied BEFORE the segment shift.
            sample += 0x108
            if (exponent > 1) sample = sample shl (exponent - 1)
        }
        if (sign != 0) sample.toShort() else (-sample).toShort()
    }

    fun encode(pcm: ShortArray, count: Int, codec: AudioCodec): ByteArray {
        val out = ByteArray(count)
        when (codec) {
            AudioCodec.PCMA -> {
                for (i in 0 until count) {
                    out[i] = linearToAlaw(pcm[i])
                }
            }
            AudioCodec.PCMU, AudioCodec.OPUS -> {
                for (i in 0 until count) {
                    out[i] = linearToUlaw(pcm[i])
                }
            }
        }
        return out
    }

    fun decode(encoded: ByteArray, offset: Int, length: Int, codec: AudioCodec): ShortArray {
        val out = ShortArray(length)
        when (codec) {
            AudioCodec.PCMA -> {
                for (i in 0 until length) {
                    out[i] = alawToPcmTable[encoded[offset + i].toInt() and 0xFF]
                }
            }
            AudioCodec.PCMU, AudioCodec.OPUS -> {
                for (i in 0 until length) {
                    out[i] = ulawToPcmTable[encoded[offset + i].toInt() and 0xFF]
                }
            }
        }
        return out
    }

    private fun linearToUlaw(pcmSample: Short): Byte {
        var sample = pcmSample.toInt()
        val sign: Int
        if (sample < 0) {
            sample = -sample
            sign = 0x80
        } else {
            sign = 0x00
        }
        if (sample > CLIP) sample = CLIP
        sample += BIAS

        var exponent = 7
        var expMask = 0x4000
        while ((sample and expMask) == 0 && exponent > 0) {
            exponent--
            expMask = expMask shr 1
        }
        val mantissa = (sample shr (exponent + 3)) and 0x0F
        val ulawByte = (sign or (exponent shl 4) or mantissa) xor 0xFF
        return ulawByte.toByte()
    }

    private fun linearToAlaw(pcmSample: Short): Byte {
        var sample = pcmSample.toInt()
        val sign: Int
        if (sample >= 0) {
            sign = 0x80
        } else {
            sign = 0x00
            sample = -sample
        }
        if (sample > 32635) sample = 32635

        val exponent: Int
        val mantissa: Int
        if (sample >= 256) {
            var exp = 7
            var mask = 0x4000
            while ((sample and mask) == 0 && exp > 1) {
                exp--
                mask = mask shr 1
            }
            exponent = exp
            mantissa = (sample shr (exponent + 3)) and 0x0F
        } else {
            exponent = 0
            mantissa = (sample shr 4) and 0x0F
        }
        val alawByte = (sign or (exponent shl 4) or mantissa) xor 0x55
        return alawByte.toByte()
    }
}
