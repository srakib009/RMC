package com.example

import com.example.data.AmarIpBalanceManager
import com.example.data.PhoneContactsProvider
import com.example.sip.AudioCodec
import com.example.sip.AudioResampler
import com.example.sip.G711Codec
import com.example.sip.SipProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SipProtocolTest {

    @Test
    fun parseUnauthorizedChallengeAndBuildDigestHeader() {
        val raw = "SIP/2.0 401 Unauthorized\r\n" +
            "Via: SIP/2.0/UDP 10.0.2.15:5060;branch=z9hG4bK-123\r\n" +
            "From: <sip:1001@pbx.example.com>;tag=abc\r\n" +
            "To: <sip:1001@pbx.example.com>;tag=xyz\r\n" +
            "Call-ID: call-1@10.0.2.15\r\n" +
            "CSeq: 1 REGISTER\r\n" +
            "WWW-Authenticate: Digest realm=\"pbx.example.com\", nonce=\"dcd98b7102dd2f0e8b11d0f600bfb0c093\", qop=\"auth\"\r\n" +
            "Content-Length: 0\r\n\r\n"

        val msg = SipProtocol.parseMessage(raw)
        assertNotNull(msg)
        assertEquals(401, msg?.statusCode)

        val challenge = SipProtocol.parseChallenge(msg!!)
        assertNotNull(challenge)
        assertEquals("pbx.example.com", challenge?.realm)

        val (headerName, headerValue) = SipProtocol.buildAuthorizationHeader(
            challenge = challenge!!,
            username = "1001",
            password = "secret",
            method = "REGISTER",
            digestUri = "sip:pbx.example.com"
        )
        assertEquals("Authorization", headerName)
        assertTrue(headerValue.contains("username=\"1001\""))
        assertTrue(headerValue.contains("qop=auth"))
        assertTrue(headerValue.contains("response=\""))
    }

    @Test
    fun parseRemoteSdpExtractsOpusAndFallbackCodecs() {
        val sdp = SipProtocol.buildSdp("192.168.1.44", 16400, AudioCodec.OPUS, includeOpus = true)
        // As an SDP answer the first supported codec of the remote m= line wins.
        val parsedOpus = SipProtocol.parseRemoteSdp(sdp, opusSupported = true)
        assertNotNull(parsedOpus)
        assertEquals("192.168.1.44", parsedOpus?.mediaIp)
        assertEquals(16400, parsedOpus?.mediaPort)
        assertEquals(AudioCodec.OPUS, parsedOpus?.codec)
        assertEquals(111, parsedOpus?.negotiatedPayloadType)

        val parsedFallback = SipProtocol.parseRemoteSdp(sdp, opusSupported = false)
        assertEquals(AudioCodec.PCMU, parsedFallback?.codec)
    }

    @Test
    fun opusIsOnlyOfferedWhenPreferred() {
        val sdp = SipProtocol.buildSdp("10.0.0.2", 4000, AudioCodec.PCMA, includeOpus = true)
        assertTrue(sdp.contains("m=audio 4000 RTP/AVP 8 0 101"))
        assertTrue(!sdp.contains("opus"))
    }

    @Test
    fun answerSdpCarriesSingleNegotiatedCodec() {
        val sdp = SipProtocol.buildSdp(
            "10.0.0.2", 4000, AudioCodec.PCMA,
            onlyCodec = AudioCodec.PCMA, onlyPayloadType = 8
        )
        assertTrue(sdp.contains("m=audio 4000 RTP/AVP 8 101"))
        assertTrue(!sdp.contains("PCMU"))
    }

    @Test
    fun remoteOfferIsResolvedByLocalPreference() {
        val offer = "v=0\r\nc=IN IP4 1.2.3.4\r\nm=audio 5000 RTP/AVP 0 8 101\r\n" +
            "a=rtpmap:0 PCMU/8000\r\na=rtpmap:8 PCMA/8000\r\n"
        val prefA = SipProtocol.localCodecPreference(AudioCodec.PCMA, false)
        assertEquals(AudioCodec.PCMA, SipProtocol.parseRemoteSdp(offer, false, prefA)?.codec)
        val prefU = SipProtocol.localCodecPreference(AudioCodec.PCMU, false)
        assertEquals(AudioCodec.PCMU, SipProtocol.parseRemoteSdp(offer, false, prefU)?.codec)
        // Answer semantics: remote order wins.
        assertEquals(AudioCodec.PCMU, SipProtocol.parseRemoteSdp(offer, false)?.codec)
    }

    @Test
    fun alawDecodeMatchesItuReferenceValues() {
        // Reference values from the ITU-T G.711 A-law table (verified against audioop.alaw2lin).
        val decoded = G711Codec.decode(byteArrayOf(0x00, 0x2A, 0x55, 0xD5.toByte(), 0xAA.toByte()), 0, 5, AudioCodec.PCMA)
        val expected = intArrayOf(-5504, -32256, -8, 8, 32256)
        for (i in expected.indices) assertEquals(expected[i], decoded[i].toInt())
    }

    @Test
    fun g711EncodeDecodeMaintainsSignalSign() {
        val samples = shortArrayOf(0, 1200, -1200, 16000, -16000)
        val encoded = G711Codec.encode(samples, samples.size, AudioCodec.PCMU)
        val decoded = G711Codec.decode(encoded, 0, encoded.size, AudioCodec.PCMU)
        assertEquals(samples.size, decoded.size)
        assertTrue(decoded[1] > 0)
        assertTrue(decoded[2] < 0)
        assertTrue(decoded[3] > 10000)
        assertTrue(decoded[4] < -10000)
    }

    @Test
    fun audioMixerClampsOverflowCleanly() {
        val a = shortArrayOf(30000, -30000, 1000)
        val b = shortArrayOf(10000, -10000, 500)
        val mixed = AudioResampler.mixClamp(a, b)
        assertEquals(Short.MAX_VALUE, mixed[0])
        assertEquals(Short.MIN_VALUE, mixed[1])
        assertEquals(1500.toShort(), mixed[2])
    }

    @Test
    fun amarIpBalanceExtractorHandlesTakaAndBdtFormats() {
        assertEquals("7.42", AmarIpBalanceManager.extractBalanceFromPageText("Account Balance: ৳ 7.42"))
        assertEquals("1250.50", AmarIpBalanceManager.extractBalanceFromPageText("Available Credit BDT 1,250.5"))
        assertEquals("125.50", AmarIpBalanceManager.extractBalanceFromPageText("Balance (BDT): Tk. 125.50"))
        assertEquals("340.00", AmarIpBalanceManager.extractBalanceFromPageText("Remaining Balance\n340"))
        assertEquals("-12.50", AmarIpBalanceManager.extractBalanceFromPageText("Balance: ৳ -12.50"))
        assertEquals("99.00", AmarIpBalanceManager.extractBalanceFromPageText("Wallet: 99 Tk"))
        assertNull(AmarIpBalanceManager.extractBalanceFromPageText("Welcome to AmarIP Login"))
    }

    @Test
    fun amarIpUriAllowListEnforcesHttpsAndDomain() {
        assertTrue(AmarIpBalanceManager.isAllowedAmarIpUri("https", "amarip.net"))
        assertTrue(AmarIpBalanceManager.isAllowedAmarIpUri("https", "portal.amarip.net"))
        assertFalse(AmarIpBalanceManager.isAllowedAmarIpUri("http", "amarip.net"))
        assertFalse(AmarIpBalanceManager.isAllowedAmarIpUri("https", "evil-amarip.net"))
        assertFalse(AmarIpBalanceManager.isAllowedAmarIpUri("https", "example.com"))
    }

    @Test
    fun phoneNumberSanitizerAndSipUriNormalizeFormattedNumbers() {
        assertEquals("+8801712345678", PhoneContactsProvider.sanitizeDialNumber("+880 1712-345678"))
        assertEquals("5551234567", PhoneContactsProvider.sanitizeDialNumber("(555) 123-4567"))
        assertEquals(
            "sip:+8801712345678@sip.amarip.net",
            SipProtocol.normalizeTargetUri("+880 1712-345678", "sip.amarip.net")
        )
        assertEquals(
            "sip:alice@sip.example.com",
            SipProtocol.normalizeTargetUri("alice@sip.example.com", "sip.amarip.net")
        )
    }

    @Test
    fun amarIpHtmlParserExtractsBalanceAndDetectsLoginForm() {
        val dashboardHtml = "<html><body><div class='balance'>Balance: &#2547; 42.50</div></body></html>"
        assertEquals("42.50" to true, AmarIpBalanceManager.extractBalanceFromHtml(dashboardHtml, "https://amarip.net/dashboard"))

        val tableHtml = "<html><body><table><tr><td>Available Balance</td><td>Tk. 125.50</td></tr></table></body></html>"
        assertEquals("125.50" to true, AmarIpBalanceManager.extractBalanceFromHtml(tableHtml, "https://amarip.net/panel"))

        val jsonHtml = "<html><script>window.__USER__={\"balance\":\"7.42\"};</script><body></body></html>"
        assertEquals("7.42" to true, AmarIpBalanceManager.extractBalanceFromHtml(jsonHtml, "https://amarip.net/app"))

        val metaHtml = "<html><head><meta http-equiv=\"refresh\" content=\"0;url=https://amarip.net/dashboard\"></head></html>"
        assertEquals("https://amarip.net/dashboard", AmarIpBalanceManager.extractMetaRefreshTarget(metaHtml))

        val loginHtml = "<html><body><form><input type=\"password\" name=\"pw\"/></form></body></html>"
        assertEquals(null to false, AmarIpBalanceManager.extractBalanceFromHtml(loginHtml, "https://amarip.net/login"))
    }
}
