package app.zira

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import zira.GameClient
import zira.GameServer
import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlin.concurrent.thread

/** The game is the page in assets/www. This shell gives it a camera, a local network and a full screen. */
class MainActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var lan: Lan
    private var wifiLock: WifiManager.WifiLock? = null
    private var pendingCamera: PermissionRequest? = null

    // Guarded by netLock: the page calls in from its own thread.
    private val netLock = Any()
    private var server: GameServer? = null
    private var client: GameClient? = null
    private var sendLine: ((String) -> Unit)? = null
    private var session = 0

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        lan = Lan(this)
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifiLock = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(mode, "zira").apply { setReferenceCounted(false) }

        web = WebView(this).apply {
            setBackgroundColor(getColor(R.color.brand))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.textZoom = 100
            settings.allowFileAccess = false
            addJavascriptInterface(Bridge(), "ZiraApp")
            webViewClient = Pages()
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) = runOnUiThread {
                    if (request.origin.host != HOST || PermissionRequest.RESOURCE_VIDEO_CAPTURE !in request.resources) request.deny()
                    else if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) grantCamera(request)
                    else { pendingCamera = request; requestPermissions(arrayOf(Manifest.permission.CAMERA), 1) }
                }
            }
        }
        setContentView(web)
        web.loadUrl("https://$HOST/index.html")
    }

    private fun grantCamera(r: PermissionRequest) = r.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        val r = pendingCamera ?: return
        pendingCamera = null
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) grantCamera(r) else r.deny()
    }

    @Suppress("DEPRECATION")
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }

    override fun onResume() { super.onResume(); web.onResume(); wifiLock?.acquire() }
    override fun onPause() { super.onPause(); web.onPause(); if (wifiLock?.isHeld == true) wifiLock?.release() }

    override fun onDestroy() {
        // Closing sockets counts as network use, which Android forbids on the main thread.
        thread { hangUp() }
        lan.stopSearching()
        web.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = web.evaluateJavascript("window.ziraBack && window.ziraBack()") { left ->
        if (left != "true") { @Suppress("DEPRECATION") super.onBackPressed() }
    }

    /** Hands one event to the page. JSON is valid JavaScript, so it can be passed as is. */
    private fun tell(kind: String, data: String) = runOnUiThread {
        if (!isDestroyed) web.evaluateJavascript("window.ziraEvent && window.ziraEvent('$kind',$data)", null)
    }

    private fun hangUp() = synchronized(netLock) {
        session++
        lan.stopAnnouncing()
        val s = server; val c = client
        server = null; client = null; sendLine = null
        s?.stop() // now, not later: the next game needs the same ports
        c?.close()
    }

    private inner class Pages : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (request.url.host != HOST) return null
            val path = request.url.path.orEmpty().trimStart('/')
            val body = asset(path) ?: return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            val mime = GameServer.mime(path)
            return WebResourceResponse(mime.substringBefore(';'), if ("charset" in mime) "utf-8" else null, body)
        }
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.host != HOST
    }

    private fun asset(path: String): InputStream? = runCatching { assets.open("www/$path") }.getOrNull()

    inner class Bridge {
        /** Starts a game on this phone. Returns {"ip","port","code"} or {"error"}. */
        @JavascriptInterface
        fun host(practice: Boolean, name: String): String = synchronized(netLock) {
            hangUp()
            val mine = session
            val out = JSONObject()
            val ip = if (practice) null else lan.address()
                ?: return out.put("error", "הטלפון לא מחובר ל-Wi-Fi. התחברו לרשת או הפעילו נקודה חמה.").toString()
            val s = GameServer(::asset, practice)
            if (ip != null) {
                try { s.listen(ip.address) } catch (_: Exception) {
                    return out.put("error", "לא הצלחנו לפתוח משחק. סגרו את האפליקציה ונסו שוב.").toString()
                }
                lan.announce { name }
                out.put("ip", ip.hostAddress).put("port", GameServer.WEB_PORT).put("code", ip.hostAddress!!.substringAfterLast('.'))
            }
            server = s
            sendLine = s.connectLocal { line -> if (session == mine) tell("line", line) }
            out.toString()
        }

        /** Joins a game by address, or by the short code on the host's screen. */
        @JavascriptInterface
        fun join(code: String): Boolean = synchronized(netLock) {
            val ip = lan.expand(code.trim()) ?: return false
            hangUp()
            val mine = session
            val c = GameClient({ line -> if (session == mine) tell("line", line) }, { if (session == mine) tell("closed", "null") })
            client = c
            sendLine = c::send
            c.connect(ip)
            true
        }

        @JavascriptInterface fun send(line: String) { synchronized(netLock) { sendLine }?.invoke(line) }
        @JavascriptInterface fun leave() = hangUp()
        @JavascriptInterface fun search() = lan.search { name, ip -> tell("found", JSONObject().put("name", name).put("ip", ip).toString()) }
        @JavascriptInterface fun stopSearch() = lan.stopSearching()
        @JavascriptInterface fun openSettings() = runOnUiThread {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    private companion object { const val HOST = "zira.local.app" }
}
