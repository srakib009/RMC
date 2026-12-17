package com.example.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.util.Log
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.AmarIpBalanceManager
import com.example.data.AmarIpBalanceState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalVoxSipColors
import com.example.ui.theme.SpaceGroteskFontFamily

private const val TAG_PORTAL = "AmarIpPortalSheet"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AmarIpPortalSheet(
    balanceState: AmarIpBalanceState,
    onPortalEvaluated: (balance: String?, isLoggedIn: Boolean, cookieHeader: String?) -> Unit,
    onDismiss: () -> Unit
) {
    val semantic = LocalVoxSipColors.current

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var currentHost by remember { mutableStateOf("amarip.net") }
    var canGoBack by remember { mutableStateOf(false) }
    var pageError by remember { mutableStateOf<String?>(null) }

    fun scheduleBalanceEvaluations(view: WebView, url: String?) {
        val targetUrl = url ?: AmarIpBalanceManager.PORTAL_URL
        val host = runCatching { Uri.parse(targetUrl).host }.getOrNull()
        if (!AmarIpBalanceManager.isAllowedAmarIpUri("https", host)) return

        val delays = listOf(350L, 1100L, 2300L)
        delays.forEachIndexed { idx, delayMs ->
            view.postDelayed({
                val cookies = AmarIpBalanceManager.collectCookiesForUrl(targetUrl)
                AmarIpBalanceManager.evaluateBalanceFromWebView(view) { balance, loggedIn ->
                    val isFinal = idx == delays.lastIndex
                    if (balance != null || !loggedIn || isFinal) {
                        onPortalEvaluated(balance, loggedIn, cookies)
                    }
                }
            }, delayMs)
        }
    }

    DisposableEffect(webViewRef) {
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
            webViewRef?.let { wv ->
                runCatching { wv.onPause() }
                runCatching { wv.stopLoading() }
                runCatching { wv.destroy() }
            }
        }
    }

    BackHandler {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            onDismiss()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.58f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 8.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.94f)
                    .navigationBarsPadding()
                    .imePadding()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountBalanceWallet,
                                contentDescription = null,
                                tint = semantic.signalCyan,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "AmarIP Portal",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFamily = SpaceGroteskFontFamily,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = null,
                                        tint = semantic.signalGreen,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = currentHost,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = JetBrainsMonoFontFamily
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        val pillColor = if (balanceState.isLoggedIn && !balanceState.balanceText.isNullOrBlank()) {
                            semantic.signalGreen
                        } else {
                            semantic.signalAmber
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = pillColor.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, pillColor.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = balanceState.displayPillText,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = pillColor,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                pageError = null
                                isLoading = true
                                val wv = webViewRef
                                if (wv != null) {
                                    if (wv.url.isNullOrBlank() || wv.url == "about:blank") {
                                        wv.loadUrl(AmarIpBalanceManager.PORTAL_URL)
                                    } else {
                                        wv.reload()
                                    }
                                }
                            },
                            modifier = Modifier.testTag("amarip_portal_reload_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Reload AmarIP portal"
                            )
                        }

                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("amarip_portal_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close AmarIP portal"
                            )
                        }
                    }

                    if (isLoading || loadProgress in 1..99) {
                        LinearProgressIndicator(
                            progress = { (loadProgress.coerceIn(5, 100)) / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp),
                            color = semantic.signalCyan
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .background(Color.White)
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                val cookieManager = CookieManager.getInstance()
                                cookieManager.setAcceptCookie(true)

                                WebView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    setBackgroundColor(android.graphics.Color.WHITE)
                                    isFocusable = true
                                    isFocusableInTouchMode = true
                                    cookieManager.setAcceptThirdPartyCookies(this, true)

                                    settings.apply {
                                        javaScriptEnabled = true
                                        domStorageEnabled = true
                                        databaseEnabled = true
                                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                        allowFileAccess = false
                                        allowContentAccess = false
                                        loadWithOverviewMode = true
                                        useWideViewPort = true
                                        javaScriptCanOpenWindowsAutomatically = true
                                        setSupportZoom(true)
                                        builtInZoomControls = true
                                        displayZoomControls = false
                                        cacheMode = WebSettings.LOAD_DEFAULT
                                    }

                                    webChromeClient = object : WebChromeClient() {
                                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                            loadProgress = newProgress
                                            if (newProgress >= 95) {
                                                isLoading = false
                                            }
                                        }

                                        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                            if (consoleMessage?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                                Log.w(
                                                    TAG_PORTAL,
                                                    "WebView JS error: ${consoleMessage.message()} (${consoleMessage.lineNumber()})"
                                                )
                                            }
                                            return super.onConsoleMessage(consoleMessage)
                                        }
                                    }

                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?
                                        ): Boolean {
                                            val uri = request?.url ?: return true
                                            if (uri.scheme.equals("http", ignoreCase = true) &&
                                                AmarIpBalanceManager.isAllowedAmarIpUri("https", uri.host)
                                            ) {
                                                val httpsUrl = uri.buildUpon().scheme("https").build().toString()
                                                view?.loadUrl(httpsUrl)
                                                return true
                                            }
                                            // Only permit HTTPS navigation inside the embedded portal
                                            return !uri.scheme.equals("https", ignoreCase = true)
                                        }

                                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                            pageError = null
                                            isLoading = true
                                            canGoBack = view?.canGoBack() == true
                                            val host = runCatching { Uri.parse(url).host }.getOrNull()
                                            if (!host.isNullOrBlank()) {
                                                currentHost = host
                                            }
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            if (view == null) return
                                            isLoading = false
                                            canGoBack = view.canGoBack()
                                            runCatching { CookieManager.getInstance().flush() }
                                            val host = runCatching { Uri.parse(url).host }.getOrNull()
                                            if (!host.isNullOrBlank()) {
                                                currentHost = host
                                            }
                                            scheduleBalanceEvaluations(view, url)
                                        }

                                        override fun doUpdateVisitedHistory(
                                            view: WebView?,
                                            url: String?,
                                            isReload: Boolean
                                        ) {
                                            super.doUpdateVisitedHistory(view, url, isReload)
                                            if (view != null && !isReload) {
                                                canGoBack = view.canGoBack()
                                                scheduleBalanceEvaluations(view, url)
                                            }
                                        }

                                        override fun onReceivedError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            error: WebResourceError?
                                        ) {
                                            if (request?.isForMainFrame == true) {
                                                val desc = error?.description?.toString().orEmpty().ifBlank { "Unable to reach portal" }
                                                val code = error?.errorCode ?: -1
                                                Log.w(TAG_PORTAL, "Portal load failed ($code): $desc")
                                                isLoading = false
                                                pageError = "$desc (code $code)"
                                            }
                                        }

                                        override fun onReceivedHttpError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            errorResponse: WebResourceResponse?
                                        ) {
                                            if (request?.isForMainFrame == true) {
                                                val status = errorResponse?.statusCode ?: return
                                                Log.w(TAG_PORTAL, "Portal HTTP error $status on ${request.url}")
                                                if (status == 401 || status == 403) {
                                                    onPortalEvaluated(null, false, null)
                                                } else if (status >= 500) {
                                                    isLoading = false
                                                    pageError = "AmarIP server returned HTTP $status."
                                                }
                                            }
                                        }

                                        override fun onReceivedSslError(
                                            view: WebView?,
                                            handler: SslErrorHandler?,
                                            error: SslError?
                                        ) {
                                            Log.w(TAG_PORTAL, "Portal SSL error: ${error?.primaryError}")
                                            handler?.cancel()
                                            isLoading = false
                                            pageError = "Secure connection failed (SSL error)."
                                        }

                                        override fun onRenderProcessGone(
                                            view: WebView?,
                                            detail: RenderProcessGoneDetail?
                                        ): Boolean {
                                            Log.e(TAG_PORTAL, "WebView render process gone (didCrash=${detail?.didCrash()})")
                                            isLoading = false
                                            pageError = "WebView renderer stopped. Tap Retry to reload."
                                            return true
                                        }
                                    }

                                    webViewRef = this
                                    onResume()
                                    post { loadUrl(AmarIpBalanceManager.PORTAL_URL) }
                                }
                            },
                            update = { view ->
                                webViewRef = view
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("amarip_portal_webview")
                        )

                        if (isLoading && loadProgress < 25 && pageError == null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.White.copy(alpha = 0.85f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(color = semantic.signalCyan)
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = "Loading AmarIP portal…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color(0xFF1E293B)
                                    )
                                }
                            }
                        }

                        pageError?.let { errMsg ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.96f))
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = semantic.signalRed,
                                        modifier = Modifier.size(44.dp)
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text(
                                        text = "Could not load AmarIP Portal",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = errMsg,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Button(
                                        onClick = {
                                            pageError = null
                                            isLoading = true
                                            webViewRef?.loadUrl(AmarIpBalanceManager.PORTAL_URL)
                                        },
                                        modifier = Modifier.testTag("amarip_portal_retry_button")
                                    ) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Retry")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
