package com.groove.music.water

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.speech.RecognizerIntent
import android.view.ViewGroup.LayoutParams
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.groove.music.data.remote.accounts.GoogleConsentBridge
import com.groove.music.ui.MainViewModel
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import okhttp3.Request

/** Puts the Water screens on the phone's screen and answers for the things only an activity can do. */
class WaterScreen(private val act: ComponentActivity, private val vm: MainViewModel) : WaterBridge.Host {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Google { fun google(): GoogleConsentBridge }

    private val parts = EntryPointAccessors.fromApplication(act.applicationContext, WaterBridge.Parts::class.java)
    private val google = EntryPointAccessors.fromApplication(act.applicationContext, Google::class.java).google()
    private val root = FrameLayout(act)
    private var web: WebView? = null
    private var bridge: WaterBridge? = null

    private var said: CompletableDeferred<Any?>? = null
    private val consent = act.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { google.deliver(it.resultCode, it.data) }
    private val permission = act.registerForActivityResult(ActivityResultContracts.RequestPermission()) { said?.complete(it) }
    private val save = act.registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { said?.complete(it) }
    private val open = act.registerForActivityResult(ActivityResultContracts.OpenDocument()) { said?.complete(it) }
    private val music = act.registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { said?.complete(it) }
    private val listen = act.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        said?.complete(if (it.resultCode == Activity.RESULT_OK) it.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() else null)
    }
    private suspend fun <I> ask(l: ActivityResultLauncher<I>, input: I): Any? {
        said?.complete(null)
        val d = CompletableDeferred<Any?>().also { said = it }
        l.launch(input)
        return d.await()
    }
    override suspend fun pickAudioPermission() = ask(permission, if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE) == true
    override suspend fun saveFile(name: String) = ask(save, name) as? Uri
    override suspend fun openFile() = ask(open, arrayOf("application/json", "text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream")) as? Uri
    override suspend fun openMusic() = (ask(music, arrayOf("audio/*")) as? List<*>).orEmpty().filterIsInstance<Uri>()
    override suspend fun hear() = runCatching { ask(listen, Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)) as? String }.getOrNull()
    override fun open(url: String) { com.groove.music.ui.screens.update.openExternalBrowserUrl(act, url) }
    override fun look(day: Boolean) {
        WindowCompat.getInsetsController(act.window, root).apply {
            isAppearanceLightStatusBars = day
            isAppearanceLightNavigationBars = day
        }
        val c = if (day) 0xFFA9DBE8.toInt() else 0xFF05060A.toInt()
        act.window.decorView.setBackgroundColor(c)
        web?.setBackgroundColor(c)
    }

    fun show() {
        act.setContentView(root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        build()
        act.lifecycleScope.launch { google.requests.collect { consent.launch(IntentSenderRequest.Builder(it.intentSender).build()) } }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, i ->
            val bars = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val keys = i.getInsets(WindowInsetsCompat.Type.ime()).bottom
            root.updatePadding(bottom = keys)
            val d = act.resources.displayMetrics.density
            js("window.grooveEdges&&grooveEdges(${bars.top / d},${if (keys > 0) 0f else bars.bottom / d},${keys > 0})")
            WindowInsetsCompat.CONSUMED
        }
        act.onBackPressedDispatcher.addCallback(act, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val w = web ?: return
                w.evaluateJavascript("(window.grooveBack&&window.grooveBack())===true") { if (it != "true") act.moveTaskToBack(true) }
            }
        })
        act.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                SoundMeter.listening = true
                web?.onResume()
                web?.resumeTimers()
                bridge?.away = false
            }
            override fun onStop(owner: LifecycleOwner) {
                // Off screen the page sleeps: no drawing, no asking for messages. The music plays on.
                SoundMeter.listening = false
                bridge?.away = true
                parts.snippets().pause()
                web?.pauseTimers()
                web?.onPause()
            }
            override fun onDestroy(owner: LifecycleOwner) { bridge?.close(); web?.destroy(); web = null }
        })
    }

    private fun js(s: String) = web?.evaluateJavascript(s, null)

    @SuppressLint("SetJavaScriptEnabled")
    private fun build() {
        val w = WebView(act)
        web = w
        w.setBackgroundColor(0xFF05060A.toInt())
        w.overScrollMode = android.view.View.OVER_SCROLL_NEVER
        w.isVerticalScrollBarEnabled = false
        w.isHapticFeedbackEnabled = true
        w.setOnLongClickListener { true }
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            textZoom = 100
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // The page's own files come from the app; what's left is covers, which never change at their address.
            // So a cover seen once shows at once, also without internet.
            cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
        }
        WebView.setWebContentsDebuggingEnabled(com.groove.music.BuildConfig.DEBUG)
        w.webViewClient = object : WebViewClient() {
            // Only Groove's own pages ever open here; everything else goes to the browser.
            override fun shouldOverrideUrlLoading(view: WebView, r: WebResourceRequest): Boolean {
                if (r.url.toString().startsWith(WATER_HOME)) return false
                if (r.isForMainFrame && r.url.scheme == "https") open(r.url.toString())
                return true
            }
            override fun shouldInterceptRequest(view: WebView, r: WebResourceRequest): WebResourceResponse? = if (r.url.toString().startsWith(WATER_HOME)) serve(r.url) else null
            override fun onRenderProcessGone(view: WebView, d: RenderProcessGoneDetail): Boolean {
                // The phone took the page's memory back: put a new one in its place. The music never stops.
                com.groove.music.LastCrash.keep(act, if (d.didCrash()) "The page crashed" else "The phone closed the page to free memory")
                bridge?.close()
                root.removeView(view)
                view.destroy()
                build()
                return true
            }
            override fun onPageFinished(view: WebView, url: String) = ViewCompat.requestApplyInsets(root)
        }
        w.webChromeClient = object : android.webkit.WebChromeClient() {
            // Sing along listens to you. Only Groove's own page may ask, only for that, and Android asks you first.
            override fun onPermissionRequest(r: android.webkit.PermissionRequest) {
                val wanted = android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE
                if (!r.origin.toString().startsWith(WATER_HOME.trimEnd('/')) || wanted !in r.resources) return r.deny()
                act.lifecycleScope.launch { if (ask(permission, Manifest.permission.RECORD_AUDIO) == true) r.grant(arrayOf(wanted)) else r.deny() }
            }
        }
        w.addJavascriptInterface(WaterBridge(w, act.lifecycleScope, vm, parts, this).also { bridge = it }, "GrooveNative")
        root.addView(w, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        w.loadUrl("${WATER_HOME}index.html")
    }

    private fun serve(u: Uri): WebResourceResponse = runCatching {
        if (u.path == "/art") return art(u.getQueryParameter("u").orEmpty())
        val path = u.path.orEmpty().trimStart('/').ifEmpty { "index.html" }
        val type = when (path.substringAfterLast('.')) {
            "html" -> "text/html"; "js" -> "text/javascript"; "css" -> "text/css"; "woff2" -> "font/woff2"; "ttf" -> "font/ttf"; "webp" -> "image/webp"; else -> "application/octet-stream"
        }
        val head = mutableMapOf("Cache-Control" to if (path == "index.html") "no-cache" else "max-age=31536000", "Access-Control-Allow-Origin" to "*")
        WebResourceResponse(type, if (type.startsWith("text")) "utf-8" else null, 200, "OK", head, act.assets.open("water/$path"))
    }.getOrElse { missing() }

    /** Covers never change at their address, so one that was here once stays, also without internet. */
    private val covers by lazy {
        parts.http().newBuilder()
            .cache(okhttp3.Cache(java.io.File(act.cacheDir, "covers"), 160L * 1024 * 1024))
            .addNetworkInterceptor { chain ->
                val got = chain.proceed(chain.request())
                if (got.isSuccessful) got.newBuilder().removeHeader("Pragma").removeHeader("Vary").header("Cache-Control", "public, max-age=31536000, immutable").build() else got
            }
            .build()
    }

    /** A cover, from the internet or the phone, for the water to reflect. */
    private fun art(u: String): WebResourceResponse {
        val head = mapOf("Cache-Control" to "max-age=604800", "Access-Control-Allow-Origin" to "*")
        if (u.startsWith("content:") || u.startsWith("file:") || u.startsWith("/")) {
            val uri = Uri.parse(u)
            // Covers only: pictures from the phone's music library, or ones Groove keeps itself.
            if (uri.scheme == "content") {
                if (uri.authority != "media" || !(uri.path.orEmpty().contains("/audio/") || act.contentResolver.getType(uri).orEmpty().startsWith("image/"))) return missing()
                return WebResourceResponse("image/jpeg", null, 200, "OK", head, act.contentResolver.openInputStream(uri) ?: return missing())
            }
            val f = java.io.File(uri.path ?: return missing()).canonicalFile
            if (listOf(act.filesDir, act.cacheDir).none { f.path.startsWith(it.canonicalPath + java.io.File.separator) } || f.extension.lowercase() !in setOf("jpg", "jpeg", "png", "webp")) return missing()
            return WebResourceResponse("image/jpeg", null, 200, "OK", head, f.inputStream())
        }
        if (!u.startsWith("https://")) return missing()
        val r = covers.newCall(Request.Builder().url(u).build()).execute()
        if (!r.isSuccessful) return missing().also { r.close() }
        return WebResourceResponse(r.header("Content-Type")?.substringBefore(';') ?: "image/jpeg", null, 200, "OK", head, r.body!!.byteStream())
    }
    private fun missing() = WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
}
