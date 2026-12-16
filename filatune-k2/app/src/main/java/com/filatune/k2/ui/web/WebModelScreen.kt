package com.filatune.k2.ui.web

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.ViewGroup
import android.view.MotionEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.filatune.k2.ui.theme.Navy900
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.backend.slicer.ModelArchive
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.max

/** Situs web di dalam aplikasi; file model yang diunduh dari situs ini langsung dibuka di Slicer. */
enum class WebSite(
    val title: String,
    val home: String,
    /** Domain milik situs: hanya halaman dari domain ini yang boleh mengirim file ke Slicer. */
    val hosts: List<String>,
    val hint: String,
    val desktopByDefault: Boolean,
) {
    DESIGN(
        "Desain 3D · SolidCraft", "https://app.solidcraft.io/", listOf("solidcraft.io"),
        "Desain di SolidCraft, lalu Export STL/3MF/OBJ (atau Send to Slicer): file langsung terbuka di tab Slicer.",
        desktopByDefault = true,
    ),
    MODELS(
        "3D Models · Printables", "https://www.printables.com/model", listOf("printables.com", "prusa3d.com"),
        "Tekan Download di halaman model: STL/3MF/OBJ (atau ZIP berisi model) langsung terbuka di tab Slicer.",
        desktopByDefault = false,
    ),
    ;

    fun owns(host: String?): Boolean = host != null && hosts.any { host == it || host.endsWith(".$it") }
}

/**
 * WebView satu situs yang bertahan selama activity hidup: berpindah tab tidak memuat ulang halaman
 * (desain SolidCraft yang sedang dikerjakan tidak hilang). Dibuat di [obtain] dengan konteks activity.
 */
class WebHolder(val site: WebSite) {
    private var web: WebView? = null
    var progress by mutableFloatStateOf(0f)
    var canGoBack by mutableStateOf(false)
    var pageTitle by mutableStateOf("")
    var status by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
    var googleLogin by mutableStateOf(false)
    var desktop by mutableStateOf(site.desktopByDefault)
        private set

    /** Versi SolidCraft yang dibundel di APK (tab Desain 3D berjalan offline), null = memakai situs online. */
    var offlineVersion by mutableStateOf<String?>(null)
        private set
    val homeUrl: String get() = if (offlineVersion != null) SolidcraftBundle.HOME else site.home

    /** Halaman yang boleh mengirim file ke Slicer: domain situs, atau bundel offline. */
    fun owns(host: String?): Boolean = site.owns(host) || (offlineVersion != null && host == SolidcraftBundle.HOST)

    /** Penerima file model yang sudah tersimpan di cache aplikasi (diperbarui tiap komposisi); file jadi miliknya. */
    var onFile: (String, File) -> Unit = { name, file -> file.delete() }
    var onChooseFiles: ((ValueCallback<Array<Uri>>) -> Unit)? = null
    /** Dipanggil saat halaman disentuh (layar penuh: bilah aplikasi disembunyikan). */
    var onPageTouch: (() -> Unit)? = null

    @Volatile private var pageHost: String? = null
    private val main = Handler(Looper.getMainLooper())
    private val pending = ConcurrentHashMap<String, Incoming>()

    private class Incoming(val name: String, val file: File, val out: FileOutputStream)

    /** Folder unduhan situs ini di cache; file dipindah/dihapus oleh penerimanya setelah dibaca. */
    private var downloadDir: File? = null
    private val downloadCounter = AtomicInteger()

    fun obtain(context: Context): WebView = web ?: run {
        if (site == WebSite.DESIGN) offlineVersion = SolidcraftBundle.version(context.assets)
        val dir = File(context.cacheDir, "web-${site.name.lowercase()}")
        // Sisa unduhan proses sebelumnya (aplikasi ditutup saat mengunduh).
        thread(name = "web-cleanup", isDaemon = true) { dir.listFiles()?.forEach { it.delete() } }
        downloadDir = dir
        create(context).also { web = it }
    }

    /** File baru untuk unduhan; null bila ruang penyimpanan tidak cukup untuk [size] byte (bila diketahui). */
    private fun newDownload(size: Long): File {
        val dir = downloadDir ?: throw IOException("tab belum siap")
        dir.mkdirs()
        val free = dir.usableSpace
        if (size > 0 && free < size + SPARE_BYTES) throw IOException(ModelArchive.noSpace(size, free))
        return File(dir, "d${System.currentTimeMillis()}-${downloadCounter.incrementAndGet()}.part")
    }

    fun goBack() { web?.goBack() }
    fun reload() { web?.reload() }
    fun home() { web?.loadUrl(homeUrl) }

    fun toggleDesktop(on: Boolean) {
        desktop = on
        web?.let { applyMode(it); it.reload() }
    }

    fun openExternally(context: Context, url: String? = null) {
        // Bundel offline hanya ada di dalam aplikasi: browser membuka versi online situs yang sama.
        val target = (url ?: web?.url)?.takeIf { Uri.parse(it).host != SolidcraftBundle.HOST } ?: site.home
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            status = "Tidak ada browser untuk membuka $target"
        }
    }

    private fun applyMode(w: WebView) {
        val base = WebSettings.getDefaultUserAgent(w.context)
        // "Desktop site": hapus penanda Mobile agar situs memberi tata letak desktop (seperti menu Chrome).
        w.settings.userAgentString = if (desktop) base.replace(" Mobile", "") else base
        w.settings.useWideViewPort = true
        w.settings.loadWithOverviewMode = desktop
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface", "ClickableViewAccessibility")
    private fun create(context: Context): WebView {
        val w = WebView(context)
        w.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        with(w.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        applyMode(w)
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            // Login Prusa Account → Printables memakai cookie lintas domain.
            setAcceptThirdPartyCookies(w, true)
        }
        w.addJavascriptInterface(Bridge(), BRIDGE)
        w.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) onPageTouch?.invoke()
            false
        }
        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                if (offlineVersion != null) SolidcraftBundle.intercept(view.context.assets, request, SHIM) else null

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme?.lowercase()
                if (scheme == "http" || scheme == "https") {
                    // Google menolak login OAuth di WebView aplikasi (kebijakan keamanan Google), jadi tidak dimuat di sini.
                    if (uri.host?.let { it == "accounts.google.com" || it.endsWith(".accounts.google.com") } == true) {
                        googleLogin = true
                        return true
                    }
                    return false
                }
                // Tautan "buka di slicer" (prusaslicer://, orcaslicer://, cura://, …) yang membawa alamat file.
                val file = uri.getQueryParameter("file") ?: uri.getQueryParameter("url")
                if (file != null && (file.startsWith("https://") || file.startsWith("http://"))) {
                    download(file, null, null, view.settings.userAgentString, view.url)
                    return true
                }
                if (scheme == "intent" || scheme == "mailto") {
                    runCatching { view.context.startActivity(Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                pageHost = url?.let { Uri.parse(it).host }
                error = null
                view.evaluateJavascript(SHIM, null)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                pageHost = url?.let { Uri.parse(it).host }
                view.evaluateJavascript(SHIM, null)
                CookieManager.getInstance().flush()
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                pageHost = url?.let { Uri.parse(it).host }
                canGoBack = view.canGoBack()
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, err: android.webkit.WebResourceError) {
                if (request.isForMainFrame) error = "Halaman gagal dimuat (${err.description}). Periksa koneksi internet lalu muat ulang."
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) { progress = newProgress / 100f }
            override fun onReceivedTitle(view: WebView, title: String?) { pageTitle = title.orEmpty() }
            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                val chooser = onChooseFiles ?: return false
                chooser(callback)
                return true
            }
        }
        w.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            when {
                url.startsWith("blob:") || url.startsWith("data:") -> {
                    val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
                    w.evaluateJavascript("window.__ftFetch && window.__ftFetch(${js(url)}, ${js(name)});", null)
                }
                else -> download(url, contentDisposition, mimeType, userAgent, w.url)
            }
        }
        w.loadUrl(homeUrl)
        return w
    }

    /** Unduh file dari halaman situs (cookie login ikut dikirim), lalu teruskan ke Slicer. */
    private fun download(url: String, contentDisposition: String?, mimeType: String?, userAgent: String, referer: String?) {
        if (!owns(pageHost)) {
            status = "Unduhan diabaikan: hanya file dari ${site.hosts.first()} yang dibuka otomatis."
            return
        }
        val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
        status = "Mengunduh $name…"
        val cookie = CookieManager.getInstance().getCookie(url)
        thread(name = "web-download", isDaemon = true) {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = true
                conn.connectTimeout = 20_000
                conn.readTimeout = 60_000
                conn.setRequestProperty("User-Agent", userAgent)
                if (cookie != null) conn.setRequestProperty("Cookie", cookie)
                if (referer != null) conn.setRequestProperty("Referer", referer)
                val code = conn.responseCode
                if (code !in 200..299) throw IllegalStateException("server menjawab HTTP $code")
                val finalName = conn.getHeaderField("Content-Disposition")?.let { URLUtil.guessFileName(url, it, conn.contentType) } ?: name
                val length = conn.contentLengthLong
                val file = newDownload(length)
                try {
                    conn.inputStream.use { input ->
                        FileOutputStream(file).use { out ->
                            val buf = ByteArray(256 * 1024)
                            var total = 0L
                            var lastShown = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                total += n
                                if (total - lastShown > max(length / 50, 1L shl 20)) {
                                    lastShown = total
                                    val text = if (length > 0) "${total * 100 / length}% dari ${mb(length)} MB" else "${mb(total)} MB"
                                    main.post { status = "Mengunduh $finalName… $text" }
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    file.delete()
                    throw e
                }
                main.post { deliver(finalName, file) }
            } catch (e: Exception) {
                main.post { status = "Unduhan gagal: ${e.message ?: e.javaClass.simpleName}" }
            }
        }
    }

    private fun deliver(name: String, file: File) {
        val size = file.length()
        status = "$name diterima (${if (size >= 1L shl 20) "${mb(size)} MB" else "${size / 1024} KB"}) → dibuka di Slicer"
        onFile(name, file)
    }

    /** Jembatan JS → aplikasi untuk file blob/data yang dibuat halaman (ekspor SolidCraft). Data dikirim per potongan base64. */
    private inner class Bridge {
        private fun allowed() = owns(pageHost)

        @JavascriptInterface
        fun begin(id: String, name: String, size: Double) {
            if (!allowed()) return
            val incoming = try {
                val file = newDownload(size.toLong())
                Incoming(name.ifBlank { "model.stl" }, file, FileOutputStream(file))
            } catch (e: IOException) {
                main.post { status = "File $name tidak bisa diterima: ${e.message}" }
                return
            }
            pending[id] = incoming
            main.post { status = "Menerima $name…" }
        }

        @JavascriptInterface
        fun chunk(id: String, base64: String) {
            val p = pending[id] ?: return
            try {
                p.out.write(Base64.decode(base64, Base64.DEFAULT))
            } catch (e: Exception) {
                drop(id)
                main.post { status = "File ${p.name} gagal diterima: ${e.message ?: e.javaClass.simpleName}" }
            }
        }

        @JavascriptInterface
        fun end(id: String) {
            val p = pending.remove(id) ?: return
            try {
                p.out.close()
            } catch (e: IOException) {
                p.file.delete()
                main.post { status = "File ${p.name} gagal diterima: ${e.message}" }
                return
            }
            main.post { deliver(p.name, p.file) }
        }

        @JavascriptInterface
        fun fail(id: String, message: String) {
            drop(id)
            main.post { status = "Ekspor gagal diterima: $message" }
        }

        private fun drop(id: String) {
            val p = pending.remove(id) ?: return
            runCatching { p.out.close() }
            p.file.delete()
        }
    }

    companion object {
        const val BRIDGE = "FilaTuneBridge"

        /** Ruang kosong yang disisakan saat mengunduh. */
        private const val SPARE_BYTES = 32L shl 20

        private fun mb(b: Long) = (b + (1 shl 19)) shr 20

        private fun js(s: String) = org.json.JSONObject.quote(s)

        /**
         * Penangkap unduhan di halaman: menyimpan Blob dari URL.createObjectURL (dan menunda revoke), lalu
         * klik <a download> ber-href blob:/data: dikirim ke aplikasi per 512 KB alih-alih diunduh browser.
         */
        val SHIM = """
            (function(){
              if (window.__ftShim) return; window.__ftShim = true;
              var B = window.$BRIDGE; if (!B) return;
              var blobs = new Map();
              var create = URL.createObjectURL.bind(URL), revoke = URL.revokeObjectURL.bind(URL);
              URL.createObjectURL = function(o){ var u = create(o); try { if (o instanceof Blob) blobs.set(u, o); } catch(e){} return u; };
              URL.revokeObjectURL = function(u){ setTimeout(function(){ blobs.delete(u); revoke(u); }, 120000); };
              function send(name, blob){
                var id = Date.now() + '-' + Math.random().toString(36).slice(2);
                B.begin(id, name || 'model', blob.size);
                var CH = 512 * 1024, off = 0;
                function next(){
                  if (off >= blob.size) { B.end(id); return; }
                  var r = new FileReader();
                  r.onload = function(){ var s = r.result; B.chunk(id, s.substring(s.indexOf(',') + 1)); off += CH; next(); };
                  r.onerror = function(){ B.fail(id, String(r.error)); };
                  r.readAsDataURL(blob.slice(off, off + CH));
                }
                next();
              }
              function grab(href, name){
                if (blobs.has(href)) { send(name, blobs.get(href)); return true; }
                if (href.indexOf('blob:') === 0 || href.indexOf('data:') === 0) {
                  fetch(href).then(function(r){ return r.blob(); }).then(function(b){ send(name, b); })
                    .catch(function(e){ B.fail('', String(e)); });
                  return true;
                }
                return false;
              }
              window.__ftFetch = grab;
              function handle(a){
                var href = a.href || '';
                if (href.indexOf('blob:') !== 0 && href.indexOf('data:') !== 0) return false;
                return grab(href, a.getAttribute('download') || '');
              }
              var click = HTMLAnchorElement.prototype.click;
              HTMLAnchorElement.prototype.click = function(){
                if (this.hasAttribute('download') && handle(this)) return;
                return click.apply(this, arguments);
              };
              document.addEventListener('click', function(e){
                var a = e.target && e.target.closest ? e.target.closest('a[download]') : null;
                if (a && handle(a)) { e.preventDefault(); e.stopPropagation(); }
              }, true);
            })();
        """.trimIndent()
    }
}

private const val AUTO_HIDE_MS = 4_000L

/** Geseran ke atas sejauh ini dari pegangan bawah memunculkan bilah lagi. */
private const val REVEAL_SWIPE_DP = 10

/**
 * Tab situs web (SolidCraft / Printables). File model yang diekspor atau diunduh dikirim ke [onModel]
 * lalu dibuka di tab Slicer.
 *
 * Dengan [navBar] tab berjalan layar penuh: bilah info atas dan menu tab bawah melayang di atas halaman,
 * hilang sendiri setelah beberapa detik atau saat halaman disentuh, dan muncul lagi dengan menggeser
 * pegangan di tepi bawah ke atas.
 */
@Composable
fun WebModelScreen(
    padding: PaddingValues,
    holder: WebHolder,
    onModel: (String, File) -> Unit,
    navBar: (@Composable () -> Unit)? = null,
) {
    holder.onFile = onModel
    var chooser by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        chooser?.onReceiveValue(uris.toTypedArray())
        chooser = null
    }
    holder.onChooseFiles = { cb ->
        chooser?.onReceiveValue(null)
        chooser = cb
        pick.launch(arrayOf("*/*"))
    }
    BackHandler(enabled = holder.canGoBack) { holder.goBack() }
    DisposableEffect(holder) { onDispose { holder.onChooseFiles = null; holder.onPageTouch = null } }

    val toolbar: @Composable () -> Unit = { WebToolbar(holder) }
    val page: @Composable (Modifier) -> Unit = { m ->
        AndroidView(
            factory = { ctx -> holder.obtain(ctx).also { (it.parent as? ViewGroup)?.removeView(it) } },
            modifier = m.testTag("web-${holder.site.name.lowercase()}"),
        )
    }

    if (navBar == null) {
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding())) {
            toolbar()
            Box(Modifier.weight(1f).fillMaxWidth()) { page(Modifier.fillMaxSize()) }
        }
    } else {
        var shown by remember { mutableStateOf(true) }
        var touched by remember { mutableIntStateOf(0) }
        val reveal: () -> Unit = { shown = true; touched += 1 }
        holder.onPageTouch = { if (holder.error == null) shown = false }
        // Tampil saat tab dibuka, ada pesan baru, atau digeser; hilang sendiri bila tidak disentuh (galat tetap tampil).
        LaunchedEffect(shown, touched, holder.error) {
            if (shown && holder.error == null) {
                delay(AUTO_HIDE_MS)
                shown = false
            }
        }
        LaunchedEffect(holder.status, holder.error) { if (holder.status != null || holder.error != null) reveal() }

        Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) { page(Modifier.fillMaxSize()) }
                RevealHandle(reveal, Modifier.padding(bottom = padding.calculateBottomPadding()))
            }
            AnimatedVisibility(
                shown,
                modifier = Modifier.align(Alignment.TopCenter),
                enter = slideInVertically { -it } + fadeIn(),
                exit = slideOutVertically { -it } + fadeOut(),
            ) {
                Box(
                    Modifier.pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Initial)
                                touched += 1
                            }
                        }
                    },
                ) { toolbar() }
            }
            AnimatedVisibility(
                shown,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) { navBar() }
        }
    }
    GoogleLoginDialog(holder)
}

/** Pegangan di tepi bawah: geser ke atas (atau ketuk) untuk memunculkan bilah info dan menu tab. */
@Composable
private fun RevealHandle(onReveal: () -> Unit, modifier: Modifier) {
    val currentReveal by rememberUpdatedState(onReveal)
    Box(
        modifier
            .fillMaxWidth()
            .height(22.dp)
            .background(Navy900)
            .pointerInput(Unit) {
                // Jarak diukur dari titik sentuh pertama (jari boleh terus naik melewati pegangan yang tipis ini).
                val threshold = REVEAL_SWIPE_DP.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var fired = false
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        if (!fired && down.position.y - change.position.y > threshold) {
                            fired = true
                            currentReveal()
                        }
                        if (fired) change.consume()
                    }
                }
            }
            .clickable(onClickLabel = "Tampilkan menu") { onReveal() }
            .semantics { contentDescription = "Geser ke atas untuk menampilkan menu" }
            .testTag("web-reveal"),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(width = 44.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(TextLow))
    }
}

@Composable
private fun WebToolbar(holder: WebHolder) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().background(Navy900).padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { holder.goBack() }, enabled = holder.canGoBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali", tint = if (holder.canGoBack) TextHigh else TextLow)
            }
            Column(Modifier.weight(1f)) {
                Text(holder.site.title, color = TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                val sub = holder.offlineVersion?.let { "Offline di aplikasi · versi ${it.substringBefore('-')}" }
                    ?: holder.pageTitle.ifBlank { holder.site.home }
                Text(sub, color = TextLow, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = { holder.toggleDesktop(!holder.desktop) }) {
                Text(if (holder.desktop) "Desktop" else "Mobile", color = SharxGreen, fontSize = 12.sp)
            }
            IconButton(onClick = { holder.reload() }) { Icon(Icons.Filled.Refresh, contentDescription = "Muat ulang", tint = TextHigh) }
            TextButton(onClick = { holder.openExternally(context) }) { Text("Chrome", color = TextMid, fontSize = 12.sp) }
        }
        if (holder.progress in 0.01f..0.99f) {
            LinearProgressIndicator(progress = { holder.progress }, modifier = Modifier.fillMaxWidth().height(2.dp), color = SharxGreen)
        }
        val note = holder.error ?: holder.status ?: holder.site.hint
        Text(
            note,
            color = if (holder.error != null) com.filatune.k2.ui.theme.StopRed else TextMid,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            modifier = Modifier.fillMaxWidth().background(Navy900).padding(horizontal = 12.dp, vertical = 4.dp).testTag("web-status"),
        )
    }
}

@Composable
private fun GoogleLoginDialog(holder: WebHolder) {
    val context = LocalContext.current
    if (holder.googleLogin) {
        AlertDialog(
            onDismissRequest = { holder.googleLogin = false },
            title = { Text("Login Google dibuka di Chrome") },
            text = {
                Text(
                    "Google tidak mengizinkan login akun Google di dalam WebView aplikasi (aturan keamanan Google), " +
                        "jadi login dengan Gmail tidak bisa dilakukan di tab ini.\n\n" +
                        "Pilihan:\n• Login dengan email & kata sandi akun situs langsung di tab ini (sesi tersimpan).\n" +
                        "• Atau buka situs di Chrome, login dengan Google di sana, unduh file model, lalu buka file " +
                        "tersebut dengan FilaTune (file STL/3MF/OBJ/ZIP langsung masuk ke Slicer).",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    holder.googleLogin = false
                    holder.openExternally(context)
                }) { Text("Buka di Chrome", color = SharxGreen) }
            },
            dismissButton = { TextButton(onClick = { holder.googleLogin = false }) { Text("Login dengan email") } },
        )
    }
}
