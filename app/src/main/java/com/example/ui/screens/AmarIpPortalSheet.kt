package com.example.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.AmarIpBalanceManager
import com.example.data.AmarIpBalanceState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalVoxSipColors
import com.example.ui.theme.SpaceGroteskFontFamily

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmarIpPortalSheet(
    balanceState: AmarIpBalanceState,
    onPortalEvaluated: (balance: String?, isLoggedIn: Boolean, cookieHeader: String?) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val semantic = LocalVoxSipColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var loadProgress by remember { mutableIntStateOf(0) }
    var currentHost by remember { mutableStateOf("amarip.net") }
    var canGoBack by remember { mutableStateOf(false) }

    val webView = remember(context) {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        WebView(context).apply {
            cookieManager.setAcceptThirdPartyCookies(this, true)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    loadProgress = newProgress
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val uri = request?.url ?: return true
                    // Only permit HTTPS navigation inside the embedded portal
                    return !uri.scheme.equals("https", ignoreCase = true)
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    canGoBack = view?.canGoBack() == true
                    val host = runCatching { android.net.Uri.parse(url).host }.getOrNull()
                    if (!host.isNullOrBlank()) {
                        currentHost = host
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (view == null) return
                    canGoBack = view.canGoBack()
                    CookieManager.getInstance().flush()
                    val host = runCatching { android.net.Uri.parse(url).host }.getOrNull()
                    if (!host.isNullOrBlank()) {
                        currentHost = host
                    }
                    if (AmarIpBalanceManager.isAllowedAmarIpUri("https", host)) {
                        val cookieHeader = CookieManager.getInstance().getCookie(AmarIpBalanceManager.PORTAL_URL)
                        view.postDelayed({
                            AmarIpBalanceManager.evaluateBalanceFromWebView(view) { balance, loggedIn ->
                                onPortalEvaluated(balance, loggedIn, cookieHeader)
                            }
                        }, 650L)
                    }
                }
            }

            loadUrl(AmarIpBalanceManager.PORTAL_URL)
        }
    }

    DisposableEffect(webView) {
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
            runCatching { webView.stopLoading() }
            runCatching { webView.destroy() }
        }
    }

    BackHandler(enabled = canGoBack) {
        if (webView.canGoBack()) {
            webView.goBack()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
        ) {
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
                    onClick = { webView.reload() },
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

            if (loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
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
            ) {
                AndroidView(
                    factory = { webView },
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("amarip_portal_webview")
                )
            }
        }
    }
}
