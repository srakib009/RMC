package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import java.net.URL
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.resume

data class AmarIpBalanceState(
    val balanceText: String? = null,
    val isLoggedIn: Boolean = false,
    val isRefreshing: Boolean = false,
    val lastUpdatedMs: Long = 0L,
    val statusNote: String = ""
) {
    val displayPillText: String
        get() = when {
            !balanceText.isNullOrBlank() -> "৳ $balanceText"
            isLoggedIn -> "৳ --"
            else -> "Login"
        }
}

class AmarIpBalanceManager(
    private val context: Context,
    private val settingsStore: SettingsStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(AmarIpBalanceState())
    val state: StateFlow<AmarIpBalanceState> = _state.asStateFlow()

    private var hiddenWebView: WebView? = null

    // A single "you are logged out" answer (a slow page, a redirect, one HTTP 401/403, a maintenance page) used to
    // erase the saved session at once. Now the verdict must be confirmed by a second, separate check.
    private var loggedOutStreak = 0
    private var lastLoggedOutSignalAt = 0L
    private var recheckJob: Job? = null

    /** True once "logged out" was seen by two checks at least 10 seconds apart. */
    private fun registerLoggedOutSignal(): Boolean {
        val now = System.currentTimeMillis()
        if (loggedOutStreak == 0 || now - lastLoggedOutSignalAt >= 10_000L) {
            loggedOutStreak++
            lastLoggedOutSignalAt = now
        }
        return loggedOutStreak >= 2
    }

    /** Keeps the saved session and balance untouched and looks again shortly. */
    private fun deferLogoutAndRecheck() {
        _state.value = _state.value.copy(isRefreshing = false, statusNote = "Rechecking session")
        recheckJob?.cancel()
        recheckJob = scope.launch {
            delay(20_000L)
            refreshBalanceInBackground()
        }
    }
    private var timeoutRunnable: Runnable? = null
    private val pendingEvalRunnables = mutableListOf<Runnable>()

    init {
        scope.launch {
            val cached = settingsStore.settings.first()
            _state.value = AmarIpBalanceState(
                balanceText = cached.amarIpBalance,
                isLoggedIn = cached.amarIpLoggedIn,
                isRefreshing = false,
                lastUpdatedMs = cached.amarIpLastUpdatedMs,
                statusNote = if (cached.amarIpLoggedIn) "Cached" else "Login required"
            )
        }
    }

    /**
     * Refreshes the AmarIP balance using stored or live WebView cookies.
     * - When no active AmarIP session exists and [allowWebViewFallback] is false, skips WebView initialization on cold launch.
     * - When a session cookie exists, fetches over HttpsURLConnection first and propagates redirect cookies.
     * - Falls back to hidden WebView if the portal renders its balance dynamically via client-side JS/AJAX.
     */
    fun refreshBalanceInBackground(allowWebViewFallback: Boolean = false) {
        scope.launch {
            if (_state.value.isRefreshing) return@launch
            val cached = settingsStore.settings.first()
            var cookieHeader = cached.amarIpCookieHeader
            // The portal draws its balance with JavaScript, so a plain HTTP fetch can't see it.
            // Whenever there is a saved session, use the hidden WebView too.
            val useWebView = allowWebViewFallback || cached.amarIpLoggedIn || !cookieHeader.isNullOrBlank()

            if (!cached.amarIpLoggedIn && cookieHeader.isNullOrBlank() && !allowWebViewFallback) {
                _state.value = _state.value.copy(
                    isRefreshing = false,
                    statusNote = "Login required"
                )
                return@launch
            }

            _state.value = _state.value.copy(isRefreshing = true, statusNote = "Syncing...")

            if (cookieHeader.isNullOrBlank() && (cached.amarIpLoggedIn || allowWebViewFallback)) {
                cookieHeader = readLiveWebViewCookies()
            }

            val startUrl = cached.amarIpPortalUrl
                ?.takeIf { u ->
                    val parsed = runCatching { Uri.parse(u) }.getOrNull()
                    isAllowedAmarIpUri(parsed?.scheme, parsed?.host)
                }
                ?: PORTAL_URL

            if (!cookieHeader.isNullOrBlank()) {
                val httpResult = fetchBalanceViaHttps(cookieHeader, startUrl)
                when (httpResult) {
                    is HttpFetchResult.Parsed -> {
                        if (httpResult.loggedIn) {
                            loggedOutStreak = 0
                        } else if (!registerLoggedOutSignal()) {
                            deferLogoutAndRecheck()
                            return@launch
                        }
                        val finalBalance = httpResult.balance ?: if (httpResult.loggedIn) _state.value.balanceText else null
                        settingsStore.updateAmarIpBalance(
                            balance = finalBalance,
                            loggedIn = httpResult.loggedIn,
                            cookieHeader = httpResult.mergedCookies ?: cookieHeader,
                            portalUrl = httpResult.resolvedUrl
                        )
                        _state.value = AmarIpBalanceState(
                            balanceText = finalBalance,
                            isLoggedIn = httpResult.loggedIn,
                            isRefreshing = false,
                            lastUpdatedMs = System.currentTimeMillis(),
                            statusNote = when {
                                !httpResult.loggedIn -> "Login required"
                                httpResult.balance != null -> "Synced"
                                else -> "Balance unavailable"
                            }
                        )
                        if (httpResult.balance != null || !httpResult.loggedIn) {
                            return@launch
                        }
                    }

                    is HttpFetchResult.Unauthorized -> {
                        Log.w(TAG, "AmarIP HTTPS fetch unauthorized (HTTP ${httpResult.statusCode})")
                        if (!registerLoggedOutSignal()) {
                            deferLogoutAndRecheck()
                            return@launch
                        }
                        settingsStore.updateAmarIpBalance(balance = null, loggedIn = false)
                        _state.value = AmarIpBalanceState(
                            balanceText = null,
                            isLoggedIn = false,
                            isRefreshing = false,
                            lastUpdatedMs = System.currentTimeMillis(),
                            statusNote = "Session expired"
                        )
                        return@launch
                    }

                    is HttpFetchResult.NetworkFailure -> {
                        Log.w(TAG, "AmarIP HTTPS fetch failed: ${httpResult.reason}")
                        if (!useWebView) {
                            _state.value = _state.value.copy(
                                isRefreshing = false,
                                statusNote = "Network error"
                            )
                            return@launch
                        }
                    }
                }
            }

            if (useWebView) {
                mainHandler.post {
                    runCatching {
                        val webView = getOrCreateHiddenWebView()
                        scheduleTimeout()
                        webView.loadUrl(startUrl)
                    }.onFailure { err ->
                        Log.e(TAG, "Failed to initialize hidden AmarIP WebView", err)
                        cancelTimeout()
                        _state.value = _state.value.copy(
                            isRefreshing = false,
                            statusNote = "WebView unavailable"
                        )
                    }
                }
            } else {
                _state.value = _state.value.copy(
                    isRefreshing = false,
                    statusNote = if (cached.amarIpLoggedIn) "Cached" else "Login required"
                )
            }
        }
    }

    /** Refresh only if the last update is older than [maxAgeMs]. Used when the app is opened or resumed. */
    fun refreshBalanceIfStale(maxAgeMs: Long = 30_000L) {
        val last = _state.value.lastUpdatedMs
        if (System.currentTimeMillis() - last < maxAgeMs) return
        refreshBalanceInBackground()
    }

    /** @param confirmed true when the user is looking at the portal page himself (its answer is final). */
    fun onPortalPageEvaluated(
        balance: String?,
        loggedIn: Boolean,
        cookieHeader: String? = null,
        portalUrl: String? = null,
        confirmed: Boolean = false
    ) {
        cancelTimeout()
        scope.launch {
            if (loggedIn) {
                loggedOutStreak = 0
            } else if (!confirmed && !registerLoggedOutSignal()) {
                deferLogoutAndRecheck()
                return@launch
            }
            val resolvedCookie = cookieHeader?.takeIf { it.isNotBlank() } ?: readLiveWebViewCookies()
            val safePortalUrl = portalUrl?.takeIf { u ->
                val p = runCatching { Uri.parse(u) }.getOrNull()
                isAllowedAmarIpUri(p?.scheme, p?.host)
            }
            val finalBalance = balance ?: if (loggedIn) _state.value.balanceText else null
            settingsStore.updateAmarIpBalance(
                balance = finalBalance,
                loggedIn = loggedIn,
                cookieHeader = resolvedCookie,
                portalUrl = safePortalUrl
            )
            _state.value = AmarIpBalanceState(
                balanceText = finalBalance,
                isLoggedIn = loggedIn,
                isRefreshing = false,
                lastUpdatedMs = System.currentTimeMillis(),
                statusNote = when {
                    !loggedIn -> "Login required"
                    finalBalance != null -> "Synced"
                    else -> "Logged in"
                }
            )
        }
    }

    private suspend fun readLiveWebViewCookies(): String? = suspendCancellableCoroutine { cont ->
        mainHandler.post {
            val cookies = runCatching { collectCookiesForUrl(PORTAL_URL) }.getOrNull()
            if (cont.isActive) cont.resume(cookies)
        }
    }

    private sealed class HttpFetchResult {
        data class Parsed(
            val balance: String?,
            val loggedIn: Boolean,
            val mergedCookies: String?,
            val resolvedUrl: String?
        ) : HttpFetchResult()

        data class Unauthorized(val statusCode: Int) : HttpFetchResult()
        data class NetworkFailure(val reason: String) : HttpFetchResult()
    }

    private fun fetchBalanceViaHttps(
        initialCookieHeader: String,
        startUrl: String = PORTAL_URL
    ): HttpFetchResult {
        val cookieJar = linkedMapOf<String, String>()
        parseCookieHeaderInto(initialCookieHeader, cookieJar)

        return try {
            var currentUrl = startUrl
            var redirects = 0
            while (redirects < 6) {
                val parsed = Uri.parse(currentUrl)
                if (!isAllowedAmarIpUri(parsed.scheme, parsed.host)) {
                    return HttpFetchResult.NetworkFailure("Blocked non-AmarIP redirect host: ${parsed.host}")
                }

                val conn = (URL(currentUrl).openConnection() as HttpsURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 8000
                    readTimeout = 8000
                    requestMethod = "GET"
                    val merged = formatCookieJar(cookieJar)
                    if (merged.isNotBlank()) {
                        setRequestProperty("Cookie", merged)
                    }
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                    )
                    setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                }

                val code = conn.responseCode
                conn.headerFields
                    ?.filterKeys { it.equals("Set-Cookie", ignoreCase = true) }
                    ?.values
                    ?.flatten()
                    ?.forEach { setCookie ->
                        val pair = setCookie.substringBefore(';').trim()
                        val eqIdx = pair.indexOf('=')
                        if (eqIdx > 0) {
                            cookieJar[pair.substring(0, eqIdx).trim()] = pair.substring(eqIdx + 1).trim()
                        }
                    }

                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (loc.isNullOrBlank()) {
                        return HttpFetchResult.NetworkFailure("Empty redirect location (HTTP $code)")
                    }
                    val resolved = URL(URL(currentUrl), loc)
                    currentUrl = if (resolved.protocol.equals("http", ignoreCase = true) &&
                        isAllowedAmarIpUri("https", resolved.host)
                    ) {
                        URL("https", resolved.host, resolved.file).toString()
                    } else {
                        resolved.toString()
                    }
                    redirects++
                    continue
                }

                if (code == 401 || code == 403) {
                    conn.disconnect()
                    return HttpFetchResult.Unauthorized(code)
                }

                if (code !in 200..299) {
                    conn.disconnect()
                    return HttpFetchResult.NetworkFailure("HTTP $code")
                }

                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()

                val metaRedirect = extractMetaRefreshTarget(body)
                if (metaRedirect != null && redirects < 5) {
                    val resolved = URL(URL(currentUrl), metaRedirect)
                    currentUrl = if (resolved.protocol.equals("http", ignoreCase = true) &&
                        isAllowedAmarIpUri("https", resolved.host)
                    ) {
                        URL("https", resolved.host, resolved.file).toString()
                    } else {
                        resolved.toString()
                    }
                    redirects++
                    continue
                }

                val (balance, loggedIn) = extractBalanceFromHtml(body, currentUrl)
                val mergedHeader = formatCookieJar(cookieJar).takeIf { it.isNotBlank() }
                return HttpFetchResult.Parsed(
                    balance = balance,
                    loggedIn = loggedIn,
                    mergedCookies = mergedHeader,
                    resolvedUrl = if (loggedIn) currentUrl else null
                )
            }
            HttpFetchResult.NetworkFailure("Too many redirects")
        } catch (t: Throwable) {
            Log.w(TAG, "HTTPS AmarIP sync error", t)
            HttpFetchResult.NetworkFailure(t.message ?: t::class.java.simpleName)
        }
    }

    private fun parseCookieHeaderInto(header: String, target: MutableMap<String, String>) {
        header.split(';').forEach { part ->
            val trimmed = part.trim()
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx > 0) {
                target[trimmed.substring(0, eqIdx).trim()] = trimmed.substring(eqIdx + 1).trim()
            }
        }
    }

    private fun formatCookieJar(jar: Map<String, String>): String =
        jar.entries.joinToString("; ") { "${it.key}=${it.value}" }

    private fun scheduleTimeout() {
        cancelTimeout()
        val runnable = Runnable {
            if (_state.value.isRefreshing) {
                Log.w(TAG, "Hidden AmarIP WebView sync timed out")
                _state.value = _state.value.copy(
                    isRefreshing = false,
                    statusNote = "Timeout"
                )
            }
        }
        timeoutRunnable = runnable
        mainHandler.postDelayed(runnable, 15_000L)
    }

    private fun cancelTimeout() {
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        timeoutRunnable = null
        pendingEvalRunnables.forEach { mainHandler.removeCallbacks(it) }
        pendingEvalRunnables.clear()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun getOrCreateHiddenWebView(): WebView {
        hiddenWebView?.let { return it }
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)

        return WebView(context.applicationContext).apply {
            cookieManager.setAcceptThirdPartyCookies(this, true)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.loadsImagesAutomatically = false
            settings.blockNetworkImage = true
            settings.userAgentString = settings.userAgentString.replace("; wv", "")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return true
                    if (uri.scheme.equals("http", ignoreCase = true) &&
                        isAllowedAmarIpUri("https", uri.host)
                    ) {
                        view?.loadUrl(uri.buildUpon().scheme("https").build().toString())
                        return true
                    }
                    return !isAllowedAmarIpUri(uri.scheme, uri.host)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (view == null) return
                    runCatching { CookieManager.getInstance().flush() }
                    val cookieStr = collectCookiesForUrl(url ?: PORTAL_URL)
                    pendingEvalRunnables.forEach { mainHandler.removeCallbacks(it) }
                    pendingEvalRunnables.clear()

                    val delays = (1..12).map { it * 1000L }
                    delays.forEachIndexed { idx, delayMs ->
                        val evalTask = Runnable {
                            evaluateBalanceFromWebView(view) { balance, loggedIn ->
                                val isFinalAttempt = idx == delays.lastIndex
                                if (balance != null || !loggedIn || isFinalAttempt) {
                                    onPortalPageEvaluated(balance, loggedIn, cookieStr, url)
                                }
                            }
                        }
                        pendingEvalRunnables.add(evalTask)
                        mainHandler.postDelayed(evalTask, delayMs)
                    }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true) {
                        Log.w(TAG, "Hidden WebView error ${error?.errorCode}: ${error?.description}")
                        cancelTimeout()
                        _state.value = _state.value.copy(
                            isRefreshing = false,
                            statusNote = "Network error"
                        )
                    }
                }

                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceResponse?
                ) {
                    if (request?.isForMainFrame == true) {
                        val status = errorResponse?.statusCode ?: return
                        Log.w(TAG, "Hidden WebView HTTP error $status on ${request.url}")
                        if (status == 401 || status == 403) {
                            cancelTimeout()
                            onPortalPageEvaluated(balance = null, loggedIn = false, cookieHeader = null)
                        }
                    }
                }

                override fun onReceivedSslError(
                    view: WebView?,
                    handler: SslErrorHandler?,
                    error: SslError?
                ) {
                    Log.w(TAG, "Hidden WebView SSL error: ${error?.primaryError}")
                    handler?.cancel()
                    cancelTimeout()
                    _state.value = _state.value.copy(
                        isRefreshing = false,
                        statusNote = "TLS error"
                    )
                }
            }
        }.also { hiddenWebView = it }
    }

    companion object {
        private const val TAG = "AmarIpBalance"
        const val PORTAL_URL = "https://amarip.net"

        fun collectCookiesForUrl(url: String): String? {
            val cm = CookieManager.getInstance()
            val merged = linkedMapOf<String, String>()
            val candidates = listOf(url, PORTAL_URL, "https://www.amarip.net")
            for (u in candidates) {
                val raw = runCatching { cm.getCookie(u) }.getOrNull().orEmpty()
                if (raw.isNotBlank()) {
                    raw.split(';').forEach { part ->
                        val trimmed = part.trim()
                        val eqIdx = trimmed.indexOf('=')
                        if (eqIdx > 0) {
                            merged[trimmed.substring(0, eqIdx).trim()] = trimmed.substring(eqIdx + 1).trim()
                        }
                    }
                }
            }
            return if (merged.isEmpty()) null else merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }

        fun isAllowedAmarIpUri(scheme: String?, host: String?): Boolean {
            if (!scheme.equals("https", ignoreCase = true)) return false
            val h = host?.lowercase(Locale.US) ?: return false
            return h == "amarip.net" || h.endsWith(".amarip.net")
        }

        internal fun extractMetaRefreshTarget(html: String): String? {
            val match = Regex(
                """<meta[^>]+http-equiv\s*=\s*["']?refresh["']?[^>]+content\s*=\s*["']?\s*\d+\s*;\s*url\s*=\s*([^"'>\s]+)""",
                RegexOption.IGNORE_CASE
            ).find(html)
            return match?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
        }

        internal fun extractBalanceFromHtml(html: String, url: String = ""): Pair<String?, Boolean> {
            val lowerHtml = html.lowercase(Locale.US)
            val lowerUrl = url.lowercase(Locale.US)
            val hasPassword = lowerHtml.contains("type=\"password\"") || lowerHtml.contains("type='password'")
            val strippedText = html
                .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
                .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
                .replace(Regex("<[^>]+>"), " ")
                .replace("&nbsp;", " ")
                .replace("&#2547;", "৳")
                .replace("&#x9f3;", "৳", ignoreCase = true)
                .replace(Regex("\\s+"), " ")
                .trim()

            val amt = extractBalanceFromPageText(strippedText)
            if (amt != null) {
                return amt to true
            }
            val jsonMatch = Regex(
                """["']?(?:balance|credit|wallet|available_balance)["']?\s*[:=]\s*["']?(-?[0-9]+(?:\.[0-9]{1,4})?)["']?""",
                RegexOption.IGNORE_CASE
            ).find(html)?.groupValues?.getOrNull(1)
            val jsonAmt = jsonMatch?.let { normalizeAmount(it) }
            if (jsonAmt != null) {
                return jsonAmt to true
            }
            val isLogin = hasPassword || "login" in lowerUrl || "signin" in lowerUrl
            return null to !isLogin
        }

        fun evaluateBalanceFromWebView(
            webView: WebView,
            onResult: (balance: String?, isLoggedIn: Boolean) -> Unit
        ) {
            val js = """
                (function() {
                    try {
                        function inspectDoc(doc) {
                            if (!doc) return { hasPassword: false, text: '', candidates: [] };
                            var hasPassword = !!doc.querySelector('input[type="password"]');
                            var bodyText = (doc.body && doc.body.innerText) ? doc.body.innerText : '';
                            var selectors = [
                                '[id*="balance" i]', '[class*="balance" i]', '[data-balance]',
                                '[id*="credit" i]', '[class*="credit" i]',
                                '[id*="wallet" i]', '[class*="wallet" i]',
                                '[id*="amount" i]', '[class*="amount" i]',
                                '[id*="fund" i]', '[class*="fund" i]'
                            ];
                            var candidates = [];
                            for (var i = 0; i < selectors.length; i++) {
                                var nodes = doc.querySelectorAll(selectors[i]);
                                for (var j = 0; j < nodes.length; j++) {
                                    var node = nodes[j];
                                    var txt = (node.innerText || node.textContent || '').trim();
                                    if (txt.length > 0 && txt.length < 120) candidates.push(txt);
                                    if (node.parentElement) {
                                        var pTxt = (node.parentElement.innerText || '').trim();
                                        if (pTxt.length > 0 && pTxt.length < 120) candidates.push(pTxt);
                                    }
                                }
                            }
                            return {
                                hasPassword: hasPassword,
                                text: bodyText,
                                candidates: candidates
                            };
                        }

                        var primary = inspectDoc(document);
                        var allTexts = [primary.text];
                        var allCandidates = primary.candidates.slice();
                        var hasPassword = primary.hasPassword;

                        var frames = document.querySelectorAll('iframe, frame');
                        for (var f = 0; f < frames.length; f++) {
                            try {
                                var fDoc = frames[f].contentDocument || (frames[f].contentWindow && frames[f].contentWindow.document);
                                var fRes = inspectDoc(fDoc);
                                if (fRes.hasPassword) hasPassword = true;
                                if (fRes.text) allTexts.push(fRes.text);
                                for (var k = 0; k < fRes.candidates.length; k++) {
                                    allCandidates.push(fRes.candidates[k]);
                                }
                            } catch (ignoreFrame) {}
                        }

                        return JSON.stringify({
                            hasPassword: hasPassword,
                            url: window.location.href || '',
                            candidates: allCandidates,
                            text: allTexts.join('\n').slice(0, 12000)
                        });
                    } catch (e) {
                        return JSON.stringify({ error: true });
                    }
                })();
            """.trimIndent()

            webView.evaluateJavascript(js) { rawJson ->
                val parsed = parseBalanceJsPayload(rawJson)
                onResult(parsed.first, parsed.second)
            }
        }

        internal fun parseBalanceJsPayload(rawJson: String?): Pair<String?, Boolean> {
            if (rawJson.isNullOrBlank() || rawJson == "null") return null to false
            return runCatching {
                val unquoted = if (rawJson.startsWith("\"") && rawJson.endsWith("\"")) {
                    JSONObject("{\"v\":$rawJson}").getString("v")
                } else rawJson
                val obj = JSONObject(unquoted)
                if (obj.optBoolean("error", false)) return@runCatching null to false

                val hasPassword = obj.optBoolean("hasPassword", false)
                val url = obj.optString("url", "").lowercase(Locale.US)
                val text = obj.optString("text", "")
                val candidatesArr = obj.optJSONArray("candidates")
                val candidates = buildList {
                    if (candidatesArr != null) {
                        for (i in 0 until candidatesArr.length()) {
                            add(candidatesArr.optString(i))
                        }
                    }
                }

                // 1. An amount with a currency right after the word "Balance" on the page.
                Regex(
                    """\bbalance\b\s*[:\-]?\s*(?:৳|bdt|tk\.?)\s*(-?[0-9][0-9,]*(?:\.[0-9]+)?)""",
                    RegexOption.IGNORE_CASE
                ).find(text)?.groupValues?.get(1)?.let { raw ->
                    normalizeAmount(raw)?.let { return@runCatching it to true }
                }
                // 2. Otherwise, a labelled amount inside a balance-like element.
                for (cand in candidates) {
                    extractBalanceFromPageText(cand)?.let { amt ->
                        return@runCatching amt to true
                    }
                }

                val isLoginPage = hasPassword || "login" in url || "signin" in url
                null to !isLoginPage
            }.getOrDefault(null to false)
        }

        internal fun extractBalanceFromPageText(text: String): String? {
            if (text.isBlank()) return null
            val numGroup = """(-?[0-9]{1,3}(?:,[0-9]{3})*(?:\.[0-9]{1,4})?|-?[0-9]+(?:[.,][0-9]{1,4})?)"""
            val currencyToken = """(?:৳|bdt\.?|tk\.?|taka|usd|\$)"""
            val patterns = listOf(
                Regex("""(?:balance|credit|wallet|available|remaining|fund)\s*(?:\([^)]{1,16}\))?\s*(?:is)?\s*[:\-]?\s*$currencyToken?\s*$numGroup""", RegexOption.IGNORE_CASE),
                Regex("""$currencyToken\s*$numGroup""", RegexOption.IGNORE_CASE),
                Regex("""$numGroup\s*$currencyToken(?:\b|(?=\s|$))""", RegexOption.IGNORE_CASE)
            )
            for (regex in patterns) {
                val match = regex.find(text)?.groupValues?.getOrNull(1)
                if (match != null) {
                    normalizeAmount(match)?.let { return it }
                }
            }
            return null
        }

        private fun normalizeAmount(raw: String): String? {
            val cleaned = if (raw.contains('.') && raw.contains(',')) {
                raw.replace(",", "")
            } else if (raw.count { it == ',' } == 1 && raw.substringAfter(',').length <= 2) {
                raw.replace(",", ".")
            } else {
                raw.replace(",", "")
            }
            val num = cleaned.toDoubleOrNull() ?: return null
            return String.format(Locale.US, "%.2f", num)
        }
    }
}
