package com.example.sip

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID

data class SipMessage(
    val startLine: String,
    val isRequest: Boolean,
    val method: String? = null,
    val requestUri: String? = null,
    val statusCode: Int? = null,
    val reasonPhrase: String? = null,
    val headers: LinkedHashMap<String, MutableList<String>> = linkedMapOf(),
    val body: String = ""
) {
    fun firstHeader(name: String): String? {
        val key = headers.keys.firstOrNull { it.equals(name, ignoreCase = true) } ?: return null
        return headers[key]?.firstOrNull()
    }

    fun allHeaders(name: String): List<String> {
        val key = headers.keys.firstOrNull { it.equals(name, ignoreCase = true) } ?: return emptyList()
        return headers[key].orEmpty()
    }

    val cseqNumber: Int?
        get() = firstHeader("CSeq")?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.toIntOrNull()

    val cseqMethod: String?
        get() = firstHeader("CSeq")?.trim()?.split(Regex("\\s+"))?.getOrNull(1)

    val callId: String?
        get() = firstHeader("Call-ID") ?: firstHeader("i")

    val contentLength: Int
        get() = (firstHeader("Content-Length") ?: firstHeader("l"))?.trim()?.toIntOrNull() ?: 0
}

data class DigestChallenge(
    val isProxy: Boolean,
    val realm: String,
    val nonce: String,
    val qop: String? = null,
    val opaque: String? = null,
    val algorithm: String = "MD5"
)

data class RemoteSdp(
    val mediaIp: String,
    val mediaPort: Int,
    val codec: AudioCodec,
    val negotiatedPayloadType: Int = codec.payloadType,
    val direction: String = "sendrecv"
)

object SipProtocol {
    private val random = SecureRandom()
    const val USER_AGENT = "RMCaller/2.0 (Android)"

    fun newBranch(): String = "z9hG4bK-${UUID.randomUUID().toString().replace("-", "").take(16)}"

    fun newTag(): String = UUID.randomUUID().toString().replace("-", "").take(10)

    fun newCallId(localIp: String): String =
        "${UUID.randomUUID().toString().replace("-", "").take(16)}@$localIp"

    fun parseMessage(raw: String): SipMessage? {
        val normalized = raw.replace("\r\n", "\n")
        val splitIdx = normalized.indexOf("\n\n")
        val headerPart = if (splitIdx >= 0) normalized.substring(0, splitIdx) else normalized
        val bodyPart = if (splitIdx >= 0) normalized.substring(splitIdx + 2) else ""
        val lines = headerPart.split("\n").filter { it.isNotBlank() }
        if (lines.isEmpty()) return null

        val startLine = lines.first().trim()
        val headers = linkedMapOf<String, MutableList<String>>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            val colon = line.indexOf(':')
            if (colon > 0) {
                val key = line.substring(0, colon).trim()
                val value = line.substring(colon + 1).trim()
                val existingKey = headers.keys.firstOrNull { it.equals(key, ignoreCase = true) } ?: key
                headers.getOrPut(existingKey) { mutableListOf() }.add(value)
            }
        }

        return if (startLine.startsWith("SIP/2.0", ignoreCase = true)) {
            val parts = startLine.split(Regex("\\s+"), limit = 3)
            val code = parts.getOrNull(1)?.toIntOrNull() ?: return null
            val reason = parts.getOrNull(2) ?: ""
            SipMessage(
                startLine = startLine,
                isRequest = false,
                statusCode = code,
                reasonPhrase = reason,
                headers = headers,
                body = bodyPart
            )
        } else {
            val parts = startLine.split(Regex("\\s+"), limit = 3)
            val method = parts.getOrNull(0)?.uppercase(Locale.US) ?: return null
            val reqUri = parts.getOrNull(1) ?: return null
            SipMessage(
                startLine = startLine,
                isRequest = true,
                method = method,
                requestUri = reqUri,
                headers = headers,
                body = bodyPart
            )
        }
    }

    fun parseChallenge(msg: SipMessage): DigestChallenge? {
        val www = msg.firstHeader("WWW-Authenticate")
        val proxy = msg.firstHeader("Proxy-Authenticate")
        val raw = www ?: proxy ?: return null
        val isProxy = www == null
        val body = raw.removePrefix("Digest").removePrefix("digest").trim()
        val params = parseDigestParams(body)
        val realm = params["realm"] ?: return null
        val nonce = params["nonce"] ?: return null
        return DigestChallenge(
            isProxy = isProxy,
            realm = realm,
            nonce = nonce,
            qop = params["qop"],
            opaque = params["opaque"],
            algorithm = params["algorithm"] ?: "MD5"
        )
    }

    private fun parseDigestParams(input: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val regex = Regex("""([a-zA-Z0-9_-]+)\s*=\s*(?:"([^"]*)"|([^,\s]+))""")
        regex.findAll(input).forEach { match ->
            val key = match.groupValues[1].lowercase(Locale.US)
            val value = match.groupValues[2].ifEmpty { match.groupValues[3] }
            result[key] = value
        }
        return result
    }

    fun buildAuthorizationHeader(
        challenge: DigestChallenge,
        username: String,
        password: String,
        method: String,
        digestUri: String,
        ncCount: Int = 1
    ): Pair<String, String> {
        val ha1 = md5Hex("$username:${challenge.realm}:$password")
        val ha2 = md5Hex("$method:$digestUri")
        val qopOptions = challenge.qop?.split(",")?.map { it.trim().lowercase(Locale.US) }.orEmpty()
        val useAuthQop = "auth" in qopOptions

        val headerName = if (challenge.isProxy) "Proxy-Authorization" else "Authorization"
        val sb = StringBuilder()
        sb.append("Digest username=\"").append(username).append("\", ")
        sb.append("realm=\"").append(challenge.realm).append("\", ")
        sb.append("nonce=\"").append(challenge.nonce).append("\", ")
        sb.append("uri=\"").append(digestUri).append("\", ")

        if (useAuthQop) {
            val nc = String.format(Locale.US, "%08x", ncCount)
            val cnonce = ByteArray(8).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
            val response = md5Hex("$ha1:${challenge.nonce}:$nc:$cnonce:auth:$ha2")
            sb.append("qop=auth, ")
            sb.append("nc=").append(nc).append(", ")
            sb.append("cnonce=\"").append(cnonce).append("\", ")
            sb.append("response=\"").append(response).append("\"")
        } else {
            val response = md5Hex("$ha1:${challenge.nonce}:$ha2")
            sb.append("response=\"").append(response).append("\"")
        }

        if (!challenge.opaque.isNullOrBlank()) {
            sb.append(", opaque=\"").append(challenge.opaque).append("\"")
        }
        sb.append(", algorithm=").append(challenge.algorithm)
        return headerName to sb.toString()
    }

    fun buildRegister(
        account: SipAccountConfig,
        localIp: String,
        localPort: Int,
        callId: String,
        cseq: Int,
        fromTag: String,
        expires: Int,
        authHeader: Pair<String, String>? = null
    ): String {
        val requestUri = "sip:${account.domain}"
        val aor = "sip:${account.username}@${account.domain}"
        val branch = newBranch()
        val transportStr = account.transport.name
        val contact = "<sip:${account.username}@$localIp:$localPort;transport=${transportStr.lowercase(Locale.US)}>"
        val display = if (account.label.isNotBlank()) "\"${account.label}\" " else ""

        return buildString {
            append("REGISTER ").append(requestUri).append(" SIP/2.0\r\n")
            append("Via: SIP/2.0/").append(transportStr).append(" ").append(localIp).append(":").append(localPort)
                .append(";rport;branch=").append(branch).append("\r\n")
            append("Max-Forwards: 70\r\n")
            append("From: ").append(display).append("<").append(aor).append(">;tag=").append(fromTag).append("\r\n")
            append("To: ").append(display).append("<").append(aor).append(">\r\n")
            append("Call-ID: ").append(callId).append("\r\n")
            append("CSeq: ").append(cseq).append(" REGISTER\r\n")
            append("Contact: ").append(contact).append(";expires=").append(expires).append("\r\n")
            append("Expires: ").append(expires).append("\r\n")
            append("Allow: INVITE, ACK, CANCEL, BYE, OPTIONS, INFO\r\n")
            append("User-Agent: ").append(USER_AGENT).append("\r\n")
            if (authHeader != null) {
                append(authHeader.first).append(": ").append(authHeader.second).append("\r\n")
            }
            append("Content-Length: 0\r\n\r\n")
        }
    }

    fun buildOptions(
        account: SipAccountConfig,
        localIp: String,
        localPort: Int,
        callId: String,
        cseq: Int,
        fromTag: String
    ): String {
        val requestUri = "sip:${account.domain}"
        val aor = "sip:${account.username}@${account.domain}"
        val branch = newBranch()
        val transportStr = account.transport.name
        return buildString {
            append("OPTIONS ").append(requestUri).append(" SIP/2.0\r\n")
            append("Via: SIP/2.0/").append(transportStr).append(" ").append(localIp).append(":").append(localPort)
                .append(";rport;branch=").append(branch).append("\r\n")
            append("Max-Forwards: 70\r\n")
            append("From: <").append(aor).append(">;tag=").append(fromTag).append("\r\n")
            append("To: <").append(aor).append(">\r\n")
            append("Call-ID: ").append(callId).append("\r\n")
            append("CSeq: ").append(cseq).append(" OPTIONS\r\n")
            append("User-Agent: ").append(USER_AGENT).append("\r\n")
            append("Content-Length: 0\r\n\r\n")
        }
    }

    fun buildInvite(
        account: SipAccountConfig,
        targetUri: String,
        localIp: String,
        localPort: Int,
        callId: String,
        cseq: Int,
        fromTag: String,
        branch: String,
        sdpBody: String,
        toTag: String? = null,
        authHeader: Pair<String, String>? = null
    ): String {
        val aor = "sip:${account.username}@${account.domain}"
        val transportStr = account.transport.name
        val contact = "<sip:${account.username}@$localIp:$localPort;transport=${transportStr.lowercase(Locale.US)}>"
        val display = if (account.label.isNotBlank()) "\"${account.label}\" " else ""
        val sdpBytes = sdpBody.toByteArray(Charsets.UTF_8)
        val toHeader = if (toTag.isNullOrBlank()) "<$targetUri>" else "<$targetUri>;tag=$toTag"

        return buildString {
            append("INVITE ").append(targetUri).append(" SIP/2.0\r\n")
            append("Via: SIP/2.0/").append(transportStr).append(" ").append(localIp).append(":").append(localPort)
                .append(";rport;branch=").append(branch).append("\r\n")
            append("Max-Forwards: 70\r\n")
            append("From: ").append(display).append("<").append(aor).append(">;tag=").append(fromTag).append("\r\n")
            append("To: ").append(toHeader).append("\r\n")
            append("Call-ID: ").append(callId).append("\r\n")
            append("CSeq: ").append(cseq).append(" INVITE\r\n")
            append("Contact: ").append(contact).append("\r\n")
            append("Allow: INVITE, ACK, CANCEL, BYE, OPTIONS, INFO\r\n")
            append("Supported: replaces\r\n")
            append("User-Agent: ").append(USER_AGENT).append("\r\n")
            if (authHeader != null) {
                append(authHeader.first).append(": ").append(authHeader.second).append("\r\n")
            }
            append("Content-Type: application/sdp\r\n")
            append("Content-Length: ").append(sdpBytes.size).append("\r\n\r\n")
            append(sdpBody)
        }
    }

    fun buildAck(
        requestUri: String,
        transport: SipTransport,
        localIp: String,
        localPort: Int,
        fromHeader: String,
        toHeader: String,
        callId: String,
        cseq: Int,
        branch: String = newBranch(),
        routeHeaders: List<String> = emptyList()
    ): String {
        return buildString {
            append("ACK ").append(requestUri).append(" SIP/2.0\r\n")
            append("Via: SIP/2.0/").append(transport.name).append(" ").append(localIp).append(":").append(localPort)
                .append(";rport;branch=").append(branch).append("\r\n")
            append("Max-Forwards: 70\r\n")
            routeHeaders.forEach { append("Route: ").append(it).append("\r\n") }
            append("From: ").append(fromHeader).append("\r\n")
            append("To: ").append(toHeader).append("\r\n")
            append("Call-ID: ").append(callId).append("\r\n")
            append("CSeq: ").append(cseq).append(" ACK\r\n")
            append("User-Agent: ").append(USER_AGENT).append("\r\n")
            append("Content-Length: 0\r\n\r\n")
        }
    }

    fun buildCancel(
        requestUri: String,
        transport: SipTransport,
        localIp: String,
        localPort: Int,
        fromHeader: String,
        toHeader: String,
        callId: String,
        cseq: Int,
        branch: String
    ): String {
        return buildString {
            append("CANCEL ").append(requestUri).append(" SIP/2.0\r\n")
            append("Via: SIP/2.0/").append(transport.name).append(" ").append(localIp).append(":").append(localPort)
                .append(";rport;branch=").append(branch).append("\r\n")
            append("Max-Forwards: 70\r\n")
            append("From: ").append(fromHeader).append("\r\n")
            append("To: ").append(toHeader).append("\r\n")
            append("Call-ID: ").append(callId).append("\r\n")
            append("CSeq: ").append(cseq).append(" CANCEL\r\n")
            append("User-Agent: ").append(USER_AGENT).append("\r\n")
            append("Content-Length: 0\r\n\r\n")
        }
    }

    fun buildBye(
        requestUri: String,
        transport: SipTransport,
        localIp: String,
        localPort: Int,
        fromHeader: String,
        toHeader: String,
        callId: String,
        cseq: Int,
        routeHeaders: List<String> = emptyList()
    ): String {
        return buildString {
            append("BYE ").append(requestUri).append(" SIP/2.0\r\n")
            append("Via: SIP/2.0/").append(transport.name).append(" ").append(localIp).append(":").append(localPort)
                .append(";rport;branch=").append(newBranch()).append("\r\n")
            append("Max-Forwards: 70\r\n")
            routeHeaders.forEach { append("Route: ").append(it).append("\r\n") }
            append("From: ").append(fromHeader).append("\r\n")
            append("To: ").append(toHeader).append("\r\n")
            append("Call-ID: ").append(callId).append("\r\n")
            append("CSeq: ").append(cseq).append(" BYE\r\n")
            append("User-Agent: ").append(USER_AGENT).append("\r\n")
            append("Content-Length: 0\r\n\r\n")
        }
    }

    fun buildDtmfInfo(
        requestUri: String,
        transport: SipTransport,
        localIp: String,
        localPort: Int,
        fromHeader: String,
        toHeader: String,
        callId: String,
        cseq: Int,
        digit: Char
    ): String {
        val body = "Signal=$digit\r\nDuration=160\r\n"
        return buildString {
            append("INFO ").append(requestUri).append(" SIP/2.0\r\n")
            append("Via: SIP/2.0/").append(transport.name).append(" ").append(localIp).append(":").append(localPort)
                .append(";rport;branch=").append(newBranch()).append("\r\n")
            append("Max-Forwards: 70\r\n")
            append("From: ").append(fromHeader).append("\r\n")
            append("To: ").append(toHeader).append("\r\n")
            append("Call-ID: ").append(callId).append("\r\n")
            append("CSeq: ").append(cseq).append(" INFO\r\n")
            append("User-Agent: ").append(USER_AGENT).append("\r\n")
            append("Content-Type: application/dtmf-relay\r\n")
            append("Content-Length: ").append(body.toByteArray(Charsets.UTF_8).size).append("\r\n\r\n")
            append(body)
        }
    }

    fun buildResponse(
        request: SipMessage,
        statusCode: Int,
        reasonPhrase: String,
        localIp: String? = null,
        localPort: Int? = null,
        localUsername: String? = null,
        transport: SipTransport = SipTransport.UDP,
        toTag: String? = null,
        sdpBody: String? = null
    ): String {
        val vias = request.allHeaders("Via")
        val from = request.firstHeader("From") ?: ""
        var to = request.firstHeader("To") ?: ""
        if (!toTag.isNullOrBlank() && !to.contains("tag=", ignoreCase = true)) {
            to = "$to;tag=$toTag"
        }
        val callId = request.callId ?: ""
        val cseq = request.firstHeader("CSeq") ?: ""
        val recordRoutes = request.allHeaders("Record-Route")

        return buildString {
            append("SIP/2.0 ").append(statusCode).append(" ").append(reasonPhrase).append("\r\n")
            vias.forEach { append("Via: ").append(it).append("\r\n") }
            recordRoutes.forEach { append("Record-Route: ").append(it).append("\r\n") }
            append("From: ").append(from).append("\r\n")
            append("To: ").append(to).append("\r\n")
            append("Call-ID: ").append(callId).append("\r\n")
            append("CSeq: ").append(cseq).append("\r\n")
            if (localIp != null && localPort != null && localUsername != null) {
                append("Contact: <sip:").append(localUsername).append("@").append(localIp).append(":").append(localPort)
                    .append(";transport=").append(transport.name.lowercase(Locale.US)).append(">\r\n")
            }
            append("User-Agent: ").append(USER_AGENT).append("\r\n")
            if (!sdpBody.isNullOrBlank()) {
                val bytes = sdpBody.toByteArray(Charsets.UTF_8)
                append("Content-Type: application/sdp\r\n")
                append("Content-Length: ").append(bytes.size).append("\r\n\r\n")
                append(sdpBody)
            } else {
                append("Content-Length: 0\r\n\r\n")
            }
        }
    }

    /**
     * Local codec preference order used both when we OFFER (buildSdp) and when we pick a codec from a
     * remote OFFER (parseRemoteSdp). Opus is only offered when the account explicitly prefers it, because
     * most SIP providers do not support it and offering it adds nothing for G.711-only servers.
     */
    fun localCodecPreference(preferredCodec: AudioCodec, opusAvailable: Boolean): List<AudioCodec> =
        buildList {
            if (preferredCodec != AudioCodec.OPUS || opusAvailable) add(preferredCodec)
            if (AudioCodec.PCMU !in this) add(AudioCodec.PCMU)
            if (AudioCodec.PCMA !in this) add(AudioCodec.PCMA)
        }

    /**
     * @param onlyCodec when set (SDP ANSWER or re-INVITE of an established call) advertise exactly this one
     *        codec, as RFC 3264 requires, so both ends keep sending the same codec.
     * @param onlyPayloadType payload type to use for [onlyCodec] (echo of the remote's dynamic PT, e.g. Opus).
     */
    fun buildSdp(
        localIp: String,
        rtpPort: Int,
        preferredCodec: AudioCodec,
        sessionId: Long = System.currentTimeMillis() / 1000L,
        direction: String = "sendrecv",
        includeOpus: Boolean = true,
        onlyCodec: AudioCodec? = null,
        onlyPayloadType: Int? = null
    ): String {
        val orderedCodecs = if (onlyCodec != null) {
            listOf(onlyCodec)
        } else {
            localCodecPreference(preferredCodec, includeOpus)
        }
        fun ptOf(codec: AudioCodec): Int =
            if (codec == onlyCodec && onlyPayloadType != null) onlyPayloadType else codec.payloadType
        return buildString {
            append("v=0\r\n")
            append("o=RMCaller ").append(sessionId).append(" ").append(sessionId).append(" IN IP4 ").append(localIp).append("\r\n")
            append("s=RM Caller Audio\r\n")
            append("c=IN IP4 ").append(localIp).append("\r\n")
            append("t=0 0\r\n")
            append("m=audio ").append(rtpPort).append(" RTP/AVP ")
            orderedCodecs.forEach { append(ptOf(it)).append(" ") }
            append("101\r\n")
            orderedCodecs.forEach { codec ->
                append("a=rtpmap:").append(ptOf(codec)).append(" ").append(codec.rtpmap).append("\r\n")
                if (codec == AudioCodec.OPUS) {
                    append("a=fmtp:").append(ptOf(codec)).append(" minptime=20;useinbandfec=1;stereo=0;sprop-stereo=0\r\n")
                }
            }
            append("a=rtpmap:101 telephone-event/8000\r\n")
            append("a=fmtp:101 0-16\r\n")
            append("a=ptime:20\r\n")
            append("a=").append(direction).append("\r\n")
        }
    }

    /**
     * @param localPreference null  -> the sender is an SDP ANSWER: take the first supported codec in the remote
     *                                m= line (that is the answerer's preferred / selected codec).
     *                        list  -> the sender is an SDP OFFER: pick by OUR preference among what it offers.
     */
    fun parseRemoteSdp(
        sdp: String,
        opusSupported: Boolean = true,
        localPreference: List<AudioCodec>? = null
    ): RemoteSdp? {
        if (sdp.isBlank()) return null
        var ip: String? = null
        var port: Int? = null
        val payloads = mutableListOf<Int>()
        val rtpmap = mutableMapOf<Int, String>()
        var direction = "sendrecv"

        sdp.replace("\r\n", "\n").split("\n").forEach { rawLine ->
            val line = rawLine.trim()
            when {
                line.startsWith("c=IN IP4 ", ignoreCase = true) -> {
                    ip = line.substring(9).trim().substringBefore('/')
                }
                line.startsWith("m=audio ", ignoreCase = true) -> {
                    val parts = line.split(Regex("\\s+"))
                    port = parts.getOrNull(1)?.toIntOrNull()
                    if (parts.size > 3) {
                        for (i in 3 until parts.size) {
                            parts[i].toIntOrNull()?.let { payloads.add(it) }
                        }
                    }
                }
                line.startsWith("a=rtpmap:", ignoreCase = true) -> {
                    val rest = line.substring(9).trim()
                    val pt = rest.substringBefore(' ').toIntOrNull()
                    val codecName = rest.substringAfter(' ', "").lowercase(Locale.US)
                    if (pt != null && codecName.isNotEmpty()) {
                        rtpmap[pt] = codecName
                    }
                }
                line.equals("a=sendonly", ignoreCase = true) -> direction = "sendonly"
                line.equals("a=recvonly", ignoreCase = true) -> direction = "recvonly"
                line.equals("a=inactive", ignoreCase = true) -> direction = "inactive"
                line.equals("a=sendrecv", ignoreCase = true) -> direction = "sendrecv"
            }
        }
        val validIp = ip ?: return null
        val validPort = port ?: return null

        val candidates = payloads.mapNotNull { pt ->
            when {
                pt == AudioCodec.PCMU.payloadType -> AudioCodec.PCMU to pt
                pt == AudioCodec.PCMA.payloadType -> AudioCodec.PCMA to pt
                opusSupported && rtpmap[pt]?.startsWith("opus/") == true -> AudioCodec.OPUS to pt
                else -> null
            }
        }
        val byLocalPreference = localPreference?.firstNotNullOfOrNull { want ->
            candidates.firstOrNull { it.first == want }
        }
        val chosen = byLocalPreference ?: candidates.firstOrNull()
        val (codec, pt) = chosen ?: (AudioCodec.PCMU to AudioCodec.PCMU.payloadType)
        return RemoteSdp(
            mediaIp = validIp,
            mediaPort = validPort,
            codec = codec,
            negotiatedPayloadType = pt,
            direction = direction
        )
    }

    fun extractUriFromHeader(headerValue: String?): String? {
        if (headerValue.isNullOrBlank()) return null
        val angleMatch = Regex("""<([^>]+)>""").find(headerValue)
        if (angleMatch != null) return angleMatch.groupValues[1].trim()
        return headerValue.substringBefore(';').trim().ifBlank { null }
    }

    fun extractDisplayName(headerValue: String?): String? {
        if (headerValue.isNullOrBlank()) return null
        val quoted = Regex("""^\s*"([^"]+)"""").find(headerValue)?.groupValues?.getOrNull(1)
        if (!quoted.isNullOrBlank()) return quoted
        val uri = extractUriFromHeader(headerValue) ?: return null
        return uri.removePrefix("sip:").removePrefix("sips:").substringBefore('@').substringBefore(';')
    }

    fun extractToTag(toHeader: String?): String? {
        if (toHeader.isNullOrBlank()) return null
        return Regex(""";\s*tag=([^;\s>]+)""", RegexOption.IGNORE_CASE)
            .find(toHeader)?.groupValues?.getOrNull(1)
    }

    fun normalizeTargetUri(dialInput: String, domain: String): String {
        val trimmed = dialInput.trim()
        if (trimmed.startsWith("sip:", ignoreCase = true) || trimmed.startsWith("sips:", ignoreCase = true)) {
            return trimmed
        }
        if ('@' in trimmed) {
            return "sip:$trimmed"
        }
        val cleaned = if (trimmed.any { it.isDigit() } && trimmed.all { it.isDigit() || it in "+*# -()." }) {
            trimmed.filter { it.isDigit() || it in "+*#" }
        } else {
            trimmed
        }
        return "sip:$cleaned@$domain"
    }

    fun redactSecretsForLog(rawSip: String): String {
        return rawSip.replace(
            Regex("""(response\s*=\s*")[^"]*(")""", RegexOption.IGNORE_CASE),
            "$1***$2"
        )
    }

    private fun md5Hex(input: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}

/**
 * Minimal RFC 5389 STUN Binding Request client to discover public NAT IP:port.
 */
object StunClient {
    private const val MAGIC_COOKIE = 0x2112A442

    fun discoverMappedAddress(stunHost: String, stunPort: Int): Pair<String, Int>? {
        return runCatching {
            val socket = DatagramSocket()
            socket.soTimeout = 1800
            socket.use { sock ->
                val txId = ByteArray(12).also { SecureRandom().nextBytes(it) }
                val request = ByteBuffer.allocate(20).apply {
                    putShort(0x0001) // Binding Request
                    putShort(0x0000) // Length 0
                    putInt(MAGIC_COOKIE)
                    put(txId)
                }.array()

                val addr = InetAddress.getByName(stunHost)
                sock.send(DatagramPacket(request, request.size, addr, stunPort))

                val buf = ByteArray(512)
                val respPacket = DatagramPacket(buf, buf.size)
                sock.receive(respPacket)
                parseBindingResponse(buf, respPacket.length, txId)
            }
        }.getOrNull()
    }

    private fun parseBindingResponse(data: ByteArray, length: Int, expectedTxId: ByteArray): Pair<String, Int>? {
        if (length < 20) return null
        val bb = ByteBuffer.wrap(data, 0, length)
        val msgType = bb.short.toInt() and 0xFFFF
        val msgLen = bb.short.toInt() and 0xFFFF
        val cookie = bb.int
        if (msgType != 0x0101 || cookie != MAGIC_COOKIE) return null
        val txId = ByteArray(12)
        bb.get(txId)
        if (!txId.contentEquals(expectedTxId)) return null

        val endPos = (20 + msgLen).coerceAtMost(length)
        while (bb.position() + 4 <= endPos) {
            val attrType = bb.short.toInt() and 0xFFFF
            val attrLen = bb.short.toInt() and 0xFFFF
            if (bb.position() + attrLen > endPos) break
            val attrStart = bb.position()
            if ((attrType == 0x0020 || attrType == 0x0001) && attrLen >= 8) {
                bb.get() // reserved
                val family = bb.get().toInt() and 0xFF
                if (family == 0x01) { // IPv4
                    val rawPort = bb.short.toInt() and 0xFFFF
                    val ipBytes = ByteArray(4)
                    bb.get(ipBytes)
                    val port: Int
                    val finalIpBytes: ByteArray
                    if (attrType == 0x0020) { // XOR-MAPPED-ADDRESS
                        port = rawPort xor (MAGIC_COOKIE ushr 16)
                        val cookieBytes = ByteBuffer.allocate(4).putInt(MAGIC_COOKIE).array()
                        finalIpBytes = ByteArray(4) { i -> (ipBytes[i].toInt() xor cookieBytes[i].toInt()).toByte() }
                    } else {
                        port = rawPort
                        finalIpBytes = ipBytes
                    }
                    val ipStr = finalIpBytes.joinToString(".") { (it.toInt() and 0xFF).toString() }
                    return ipStr to port
                }
            }
            val paddedLen = (attrLen + 3) and 3.inv()
            bb.position((attrStart + paddedLen).coerceAtMost(endPos))
        }
        return null
    }
}
