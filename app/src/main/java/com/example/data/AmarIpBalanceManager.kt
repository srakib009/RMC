package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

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
    private var timeoutRunnable: Runnable? = null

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
     * Lightweight background balance sync:
     * - When no active AmarIP session exists, avoids eagerly initializing Chromium WebView on launch.
     * - When a session cookie is present, fetches balance over HttpsURLConnection first (zero WebView overhead).
     * - Falls back to hidden WebView only on explicit user refresh if the page requires client-side JS.
     */
    fun refreshBalanceInBackground(allowWebViewFallback: Boolean = false) {
        scope.launch {
            if (_state.value.isRefreshing) return@launch
            val cached = settingsStore.settings.first()
            val cookieHeader = cached.amarIpCookieHeader

            if (!cached.amarIpLoggedIn && cookieHeader.isNullOrBlank() && !allowWebViewFallback) {
                _state.value = _state.value.copy(
                    isRefreshing = false,
                    statusNote = "Login required"
                )
                return@launch
            }

            _state.value = _state.value.copy(isRefreshing = true, statusNote = "Syncing...")

            if (!cookieHeader.isNullOrBlank()) {
                val httpResult = fetchBalanceViaHttps(cookieHeader)
                if (httpResult != null) {
                    val (balance, loggedIn) = httpResult
                    if (balance != null || !loggedIn) {
                        val finalBalance = balance ?: if (loggedIn) _state.value.balanceText else null
                        settingsStore.updateAmarIpBalance(
                            balance = finalBalance,
                            loggedIn = loggedIn
                        )
                        _state.value = AmarIpBalanceState(
                            balanceText = finalBalance,
                            isLoggedIn = loggedIn,
                            isRefreshing = false,
                            lastUpdatedMs = System.currentTimeMillis(),
                            statusNote = if (loggedIn) "Synced" else "Login required"
                        )
                        return@launch
                    }
                }
            }

            if (allowWebViewFallback) {
                mainHandler.post {
                    val webView = getOrCreateHiddenWebView()
                    scheduleTimeout()
                    webView.loadUrl(PORTAL_URL)
                }
            } else {
                _state.value = _state.value.copy(
                    isRefreshing = false,
                    statusNote = if (cached.amarIpLoggedIn) "Cached" else "Login required"
                )
            }
        }
    }

    fun onPortalPageEvaluated(balance: String?, loggedIn: Boolean, cookieHeader: String? = null) {
        cancelTimeout()
        scope.launch {
            val finalBalance = balance ?: if (loggedIn) _state.value.balanceText else null
            settingsStore.updateAmarIpBalance(
                balance = finalBalance,
                loggedIn = loggedIn,
                cookieHeader = cookieHeader
            )
            _state.value = AmarIpBalanceState(
                balanceText = finalBalance,
                isLoggedIn = loggedIn,
                isRefreshing = false,
                lastUpdatedMs = System.currentTimeMillis(),
                statusNote = if (loggedIn) "Synced" else "Login required"
            )
        }
    }

    private fun fetchBalanceViaHttps(cookieHeader: String): Pair<String?, Boolean>? {
        return runCatching {
            var currentUrl = PORTAL_URL
            var redirects = 0
            while (redirects < 4) {
                val parsed = Uri.parse(currentUrl)
                if (!isAllowedAmarIpUri(parsed.scheme, parsed.host)) return@runCatching null
                val conn = (URL(currentUrl).openConnection() as HttpsURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 8000
                    readTimeout = 8000
                    requestMethod = "GET"
                    setRequestProperty("Cookie", cookieHeader)
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) RMCaller/2.0")
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (loc.isNullOrBlank()) return@runCatching null
                    val nextUri = URL(URL(currentUrl), loc).toString()
                    currentUrl = nextUri
                    redirects++
                    continue
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                return@runCatching extractBalanceFromHtml(body, currentUrl)
            }
            null
        }.getOrNull()
    }

    private fun scheduleTimeout() {
        cancelTimeout()
        val runnable = Runnable {
            if (_state.value.isRefreshing) {
                _state.value = _state.value.copy(
                    isRefreshing = false,
                    statusNote = "Timeout"
                )
            }
        }
        timeoutRunnable = runnable
        mainHandler.postDelayed(runnable, 14_000L)
    }

    private fun cancelTimeout() {
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        timeoutRunnable = null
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
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.loadsImagesAutomatically = false
            settings.blockNetworkImage = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return true
                    return !isAllowedAmarIpUri(uri.scheme, uri.host)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (view == null) return
                    CookieManager.getInstance().flush()
                    val cookieStr = CookieManager.getInstance().getCookie(PORTAL_URL)
                    mainHandler.postDelayed({
                        evaluateBalanceFromWebView(view) { balance, loggedIn ->
                            onPortalPageEvaluated(balance, loggedIn, cookieStr)
                        }
                    }, 700L)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true) {
                        cancelTimeout()
                        _state.value = _state.value.copy(
                            isRefreshing = false,
                            statusNote = "Network error"
                        )
                    }
                }
            }
        }.also { hiddenWebView = it }
    }

    companion object {
        const val PORTAL_URL = "https://amarip.net"

        fun isAllowedAmarIpUri(scheme: String?, host: String?): Boolean {
            if (!scheme.equals("https", ignoreCase = true)) return false
            val h = host?.lowercase(Locale.US) ?: return false
            return h == "amarip.net" || h.endsWith(".amarip.net")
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
                        var hasPassword = !!document.querySelector('input[type="password"]');
                        var bodyText = (document.body && document.body.innerText) ? document.body.innerText : '';
                        var url = window.location.href || '';
                        var selectors = [
                            '[id*="balance" i]', '[class*="balance" i]',
                            '[id*="credit" i]', '[class*="credit" i]',
                            '[id*="wallet" i]', '[class*="wallet" i]',
                            '[id*="amount" i]', '[class*="amount" i]'
                        ];
                        var candidateTexts = [];
                        for (var i = 0; i < selectors.length; i++) {
                            var nodes = document.querySelectorAll(selectors[i]);
                            for (var j = 0; j < nodes.length; j++) {
                                var txt = (nodes[j].innerText || '').trim();
                                if (txt.length > 0 && txt.length < 80) candidateTexts.push(txt);
                            }
                        }
                        return JSON.stringify({
                            hasPassword: hasPassword,
                            url: url,
                            candidates: candidateTexts,
                            text: bodyText.slice(0, 6000)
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

                for (cand in candidates) {
                    extractFormattedAmount(cand)?.let { amt ->
                        return@runCatching amt to true
                    }
                }

                val textAmount = extractBalanceFromPageText(text)
                if (textAmount != null) {
                    return@runCatching textAmount to true
                }

                val isLoginPage = hasPassword || "login" in url || "signin" in url
                null to !isLoginPage
            }.getOrDefault(null to false)
        }

        internal fun extractBalanceFromPageText(text: String): String? {
            if (text.isBlank()) return null
            val numGroup = """([0-9]{1,3}(?:,[0-9]{3})*(?:\.[0-9]{1,4})?|[0-9]+(?:[.,][0-9]{1,4})?)"""
            val patterns = listOf(
                Regex("""(?:balance|credit|wallet|available)\s*[:\-]?\s*(?:৳|bdt|tk|taka|\$)?\s*$numGroup""", RegexOption.IGNORE_CASE),
                Regex("""(?:৳|bdt)\s*$numGroup""", RegexOption.IGNORE_CASE),
                Regex("""$numGroup\s*(?:৳|bdt|tk)\b""", RegexOption.IGNORE_CASE)
            )
            for (regex in patterns) {
                val match = regex.find(text)?.groupValues?.getOrNull(1)
                if (match != null) {
                    return normalizeAmount(match)
                }
            }
            return null
        }

        private fun extractFormattedAmount(snippet: String): String? {
            val match = Regex("""([0-9]{1,3}(?:,[0-9]{3})*(?:\.[0-9]{1,4})?|[0-9]+(?:[.,][0-9]{1,4})?)""")
                .find(snippet)?.groupValues?.getOrNull(1)
                ?: return null
            return normalizeAmount(match)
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
