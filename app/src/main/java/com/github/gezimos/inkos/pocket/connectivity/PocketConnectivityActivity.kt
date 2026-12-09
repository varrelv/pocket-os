package com.github.gezimos.inkos.pocket.connectivity

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketActivity
import com.github.gezimos.inkos.pocket.PocketButton
import com.github.gezimos.inkos.pocket.PocketTokens
import com.github.gezimos.inkos.pocket.ProvidePocketType
import com.github.gezimos.inkos.style.InkOSTheme
import com.github.gezimos.inkos.style.Theme

/**
 * User-initiated Wi-Fi sign-in for devices whose firmware does not automatically show
 * Android's captive-portal window. This is a normal Pocket OS screen; it does not need
 * privileged permissions, change Wi-Fi configuration, or run a background service.
 */
class PocketConnectivityActivity : PocketActivity() {
    companion object {
        fun start(ctx: Context) = ctx.startActivity(
            Intent(ctx, PocketConnectivityActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            InkOSTheme {
                ProvidePocketType {
                    ConnectivityScreen(Theme.colors.text, Theme.colors.background, resumeTick.intValue) { finish() }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue += 1
    }
}

private data class NetworkSnapshot(
    val connected: Boolean,
    val internet: Boolean,
    val validated: Boolean,
    val captivePortal: Boolean,
    val transport: String,
    val portalUrl: String?
)

private fun networkSnapshot(context: Context): NetworkSnapshot {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network = cm.activeNetwork
    val caps = network?.let { cm.getNetworkCapabilities(it) }
    return NetworkSnapshot(
        connected = network != null,
        internet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
        validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
        captivePortal = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) == true,
        transport = when {
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Cellular"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "Ethernet"
            else -> "Unknown"
        },
        // Captive-portal API URLs are hidden behind Android system permissions on standard apps.
        // The embedded browser therefore starts with an HTTP redirect-friendly fallback URL.
        portalUrl = null
    )
}

@Composable
private fun ConnectivityScreen(ink: Color, paper: Color, resumeTick: Int, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    var refresh by remember { mutableIntStateOf(0) }
    val snapshot = remember(resumeTick, refresh) { networkSnapshot(ctx) }
    var url by remember(resumeTick, refresh) {
        mutableStateOf(snapshot.portalUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: "http://neverssl.com")
    }
    var showBrowser by remember { mutableStateOf(false) }
    var pageTitle by remember { mutableStateOf("No page loaded") }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var requestedUrl by remember { mutableStateOf<String?>(null) }
    var browserError by remember { mutableStateOf<String?>(null) }

    fun loadLoginPage() {
        showBrowser = true
        browserError = null
        requestedUrl = normalizeHttpUrl(url)
        webView?.let { view -> view.loadUrl(requestedUrl!!); view.tag = requestedUrl }
    }

    Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Connectivity", color = ink, fontSize = type.title, fontWeight = FontWeight.Bold)
            PocketButton("Back", ink, onClick = onClose)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = PocketTokens.screenPad)
        ) {
            Text("NETWORK STATUS", color = PocketTokens.secondary(ink), fontSize = type.caption, fontWeight = FontWeight.Bold)
            StatusRow("Connection", if (snapshot.connected) "Connected" else "Not connected", ink)
            StatusRow("Network type", snapshot.transport, ink)
            StatusRow("Internet capability", yesNo(snapshot.internet), ink)
            StatusRow("Internet validated", yesNo(snapshot.validated), ink)
            StatusRow("Captive portal detected", yesNo(snapshot.captivePortal), ink)
            Spacer(Modifier.height(8.dp))
            PocketButton("Refresh status", ink) { refresh++ }

            Spacer(Modifier.height(16.dp))
            Text("SIGN IN TO WI-FI", color = PocketTokens.secondary(ink), fontSize = type.caption, fontWeight = FontWeight.Bold)
            Text(
                "If this network requires a browser login, open the sign-in page below. Your login stays in this on-device WebView.",
                color = ink, fontSize = type.label, modifier = Modifier.padding(top = 5.dp, bottom = 10.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PocketButton("Android sign-in", ink) { launchSystemPortal(ctx) { loadLoginPage() } }
                PocketButton("Open login page", ink) { loadLoginPage() }
            }
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                label = { Text("Login URL") },
                singleLine = true
            )
            Text(
                "Most captive portals redirect this address to their sign-in page. If yours does not, enter the URL supplied by the network administrator.",
                color = PocketTokens.secondary(ink), fontSize = type.caption, modifier = Modifier.padding(top = 4.dp)
            )
            PocketButton("Load address", ink) { loadLoginPage() }

            if (showBrowser) {
                Spacer(Modifier.height(14.dp))
                Text("LOGIN BROWSER", color = PocketTokens.secondary(ink), fontSize = type.caption, fontWeight = FontWeight.Bold)
                Text(pageTitle, color = ink, fontSize = type.label, modifier = Modifier.padding(vertical = 6.dp))
                browserError?.let { Text(it, color = ink, fontSize = type.caption) }
                AndroidView(
                    modifier = Modifier.fillMaxWidth().height(390.dp).background(Color.White),
                    factory = { viewContext ->
                        WebView(viewContext).apply {
                            webView = this
                            requestedUrl?.let { loadUrl(it); tag = it }
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.loadsImagesAutomatically = true
                            settings.javaScriptCanOpenWindowsAutomatically = false
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.setSupportMultipleWindows(false)
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webChromeClient = object : WebChromeClient() {
                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    pageTitle = title?.takeIf { it.isNotBlank() } ?: "Login page"
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val scheme = request?.url?.scheme?.lowercase()
                                    return scheme != "http" && scheme != "https"
                                }
                                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: android.webkit.WebResourceError?) {
                                    if (request?.isForMainFrame == true) browserError = "Page could not load. Check the URL or Wi-Fi connection."
                                }
                            }
                        }
                    },
                    update = { view ->
                        webView = view
                        val target = requestedUrl
                        if (target != null && view.tag != target) { view.loadUrl(target); view.tag = target }
                    }
                )
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PocketButton("Back", ink) { webView?.goBack() }
                    PocketButton("Reload", ink) { webView?.reload() }
                    PocketButton("Close browser", ink) { showBrowser = false; webView?.stopLoading() }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text("AFTER SIGN-IN", color = PocketTokens.secondary(ink), fontSize = type.caption, fontWeight = FontWeight.Bold)
            Text(
                "Return here and refresh status. Internet validated = Yes means Android considers the connection usable. Some networks may still restrict individual sites.",
                color = ink, fontSize = type.label, modifier = Modifier.padding(top = 5.dp, bottom = 24.dp)
            )
        }
    }
}

@Composable
private fun StatusRow(label: String, value: String, ink: Color) {
    val type = LocalPocketType.current
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = ink, fontSize = type.label)
        Text(value, color = ink, fontSize = type.label, fontWeight = FontWeight.Bold)
    }
}

private fun yesNo(value: Boolean) = if (value) "Yes" else "No"

private fun normalizeHttpUrl(input: String): String {
    val trimmed = input.trim()
    val withScheme = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) trimmed else "http://$trimmed"
    val uri = runCatching { android.net.Uri.parse(withScheme) }.getOrNull()
    return if (uri?.scheme in listOf("http", "https") && !uri.host.isNullOrBlank()) withScheme else "http://neverssl.com"
}

private fun launchSystemPortal(context: Context, fallback: () -> Unit) {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network: Network? = cm.activeNetwork
    val intent = Intent("android.net.conn.CAPTIVE_PORTAL_SIGN_IN").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (network != null) putExtra(ConnectivityManager.EXTRA_NETWORK, network)
    }
    val launched = runCatching { context.startActivity(intent); true }.getOrDefault(false)
    if (!launched) fallback()
    // If the firmware exposes the activity but does not provide the system-owned CaptivePortal token,
    // the user can still use the embedded WebView button.
}
