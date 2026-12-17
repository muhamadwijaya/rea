package com.sharx.code.backend.runner

import com.sharx.code.backend.local.SettingsStore
import com.sharx.code.backend.model.LanguageInfo
import com.sharx.code.backend.model.Lesson
import com.sharx.code.backend.model.RunResult
import com.sharx.code.backend.model.RunSource
import com.sharx.code.backend.model.RunnerKind
import com.sharx.code.backend.remote.AiTutor

/**
 * Menentukan cara menjalankan kode:
 * - HTML/CSS/JavaScript: dijalankan sungguhan di WebView perangkat (visual + console).
 * - Bahasa lain: output contoh yang sudah diverifikasi; kode yang diubah dijalankan oleh Gemini (simulasi).
 */
class CodeRunner(private val ai: AiTutor, private val settings: SettingsStore) {

    fun isLive(language: LanguageInfo) = language.runner != RunnerKind.CONSOLE

    suspend fun run(language: LanguageInfo, lesson: Lesson?, code: String): RunResult {
        if (isLive(language)) {
            return RunResult(
                visualHtml = WebDocuments.build(language.runner, code, lesson?.html.orEmpty()),
                source = RunSource.LIVE,
            )
        }
        val unchanged = lesson != null && normalize(code) == normalize(lesson.code)
        if (unchanged && lesson != null) {
            return RunResult(
                stdout = lesson.output,
                visualHtml = lesson.preview,
                source = if (lesson.source == "ai") RunSource.AI else RunSource.VERIFIED,
                note = if (lesson.source == "ai") "Output contoh dibuat oleh Gemini AI." else "",
            )
        }
        if (!settings.current.hasApiKey) {
            return RunResult(
                stdout = lesson?.output.orEmpty(),
                visualHtml = lesson?.preview.orEmpty(),
                source = RunSource.INFO,
                note = "Kode diubah. Tambahkan API key Google AI Studio di Pengaturan agar kode yang diubah " +
                    "bisa dijalankan. Menampilkan output contoh asli.",
            )
        }
        return ai.runCode(language, code)
    }

    private fun normalize(code: String) = code.replace("\r\n", "\n").trim()
}

/** Pembuat dokumen HTML untuk panel Visual (WebView). */
object WebDocuments {
    private const val HEAD =
        "<meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"

    fun build(runner: RunnerKind, code: String, scaffold: String): String = when (runner) {
        RunnerKind.HTML -> if (code.contains("<html", ignoreCase = true) || code.contains("<body", ignoreCase = true)) {
            code
        } else {
            "<!doctype html><html><head>$HEAD</head><body>$code</body></html>"
        }
        RunnerKind.CSS -> "<!doctype html><html><head>$HEAD<style>$code</style></head><body>" +
            scaffold.ifBlank { DEFAULT_CSS_SCAFFOLD } + "</body></html>"
        RunnerKind.JAVASCRIPT -> javascript(code)
        RunnerKind.CONSOLE -> wrapPreview(code)
    }

    /** Membungkus potongan HTML pratinjau (mis. dari AI) menjadi dokumen utuh. */
    fun wrapPreview(html: String): String =
        if (html.contains("<html", ignoreCase = true)) html
        else "<!doctype html><html><head>$HEAD</head><body style=\"margin:0\">$html</body></html>"

    private fun javascript(code: String): String {
        // Hindari penutupan tag script lebih awal jika kode memuat "</script>".
        val safe = code.replace("</script", "<\\/script", ignoreCase = true)
        return """<!doctype html><html><head>$HEAD
<style>
body{font-family:system-ui,sans-serif;margin:0;padding:14px;background:#ffffff;color:#0B1D3A}
#app:empty{display:none}
#app{margin-bottom:12px}
#__console{font:13px/1.5 monospace;background:#0B1D3A;color:#E8EEF9;border-radius:10px;padding:10px 12px;margin:0;white-space:pre-wrap;word-break:break-word;min-height:40px}
#__console .warn{color:#FFE58F}#__console .error{color:#FF9B9B}
#__console:empty::before{content:'(tidak ada output console)';color:#7D8FB3}
</style></head><body><div id="app"></div><pre id="__console"></pre>
<script>
(function(){
  var out=document.getElementById('__console');
  function q(s){return "'"+String(s).replace(/\\/g,'\\\\').replace(/'/g,"\\'")+"'";}
  function insp(v,d){
    if(v===null)return 'null'; if(v===undefined)return 'undefined';
    var t=typeof v;
    if(t==='string')return d?q(v):v;
    if(t==='number'||t==='boolean'||t==='bigint')return t==='bigint'?v+'n':String(v);
    if(t==='function')return '[Function: '+(v.name||'(anonymous)')+']';
    if(t==='symbol')return v.toString();
    if(v instanceof Error)return v.stack||String(v);
    if(d>2)return Array.isArray(v)?'[Array]':'[Object]';
    if(Array.isArray(v))return v.length?'[ '+v.map(function(x){return insp(x,d+1)}).join(', ')+' ]':'[]';
    if(v instanceof Map)return 'Map('+v.size+') {'+(v.size?' '+Array.from(v).map(function(e){return insp(e[0],d+1)+' => '+insp(e[1],d+1)}).join(', ')+' ':'')+'}';
    if(v instanceof Set)return 'Set('+v.size+') {'+(v.size?' '+Array.from(v).map(function(x){return insp(x,d+1)}).join(', ')+' ':'')+'}';
    if(v instanceof Date)return v.toISOString();
    var k=Object.keys(v); var n=(v.constructor&&v.constructor.name&&v.constructor.name!=='Object')?v.constructor.name+' ':'';
    if(!k.length)return n+'{}';
    return n+'{ '+k.map(function(key){return (/^[A-Za-z_$][\w$]*$/.test(key)?key:q(key))+': '+insp(v[key],d+1)}).join(', ')+' }';
  }
  ['log','info','warn','error','debug'].forEach(function(kind){
    var orig=console[kind];
    console[kind]=function(){
      var line=Array.prototype.map.call(arguments,function(a){return insp(a,0)}).join(' ');
      var el=document.createElement('div'); el.className=kind; el.textContent=line; out.appendChild(el);
      orig.call(console,(kind==='error'?'[error] ':kind==='warn'?'[warn] ':'')+line);
    };
  });
  console.table=function(rows){console.log(rows)};
  window.addEventListener('error',function(e){console.error('Uncaught '+(e.error&&e.error.name?e.error.name+': ':'')+e.message)});
  window.addEventListener('unhandledrejection',function(e){console.error('Uncaught (in promise) '+insp(e.reason,0))});
})();
</script>
<script>
$safe
</script></body></html>"""
    }

    private const val DEFAULT_CSS_SCAFFOLD = """
<div class="container">
  <h1 class="title">Halo SHARX CODE</h1>
  <p class="text">Ubah CSS lalu tekan Jalankan untuk melihat hasilnya.</p>
  <button class="btn">Tombol</button>
  <div class="box">Kotak</div>
</div>"""
}
