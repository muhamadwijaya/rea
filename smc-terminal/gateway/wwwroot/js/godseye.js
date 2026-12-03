// GOD'S EYE tab: God's Eye View (Bilawal Sidhu, MIT; github.com/bilawalsidhu/gods-eye-view), the official app run
// unmodified, so every feature is its own. Installed, run and stopped through /api/godseye/… of the app it runs in.
//   desktop (the SHARX window): the gateway runs it on this PC, and the window shows it in a browser view of its own
//     over this tab's stage (godseye:show|hide|reload messages to MainForm). It is a top-level page there, as in a
//     browser tab: God's Eye View refuses to be framed by another page (X-Frame-Options DENY, frame-ancestors 'none'),
//     and its embed mode (?embed=1) shows the globe without its panels.
//   browser (start-browser): the same server, opened in a browser tab of its own (BUKA GOD'S EYE VIEW).
//   Android: the phone runs it itself, without a PC (app/godseye_phone.py, with the Node.js and esbuild the APK
//     carries), and the app shows it the same way over this tab's stage, in a WebView of its own (SharxGodsEye bridge,
//     GodsEyeHooks.java: show|hide|reload|full|state); ⛶ LAYAR PENUH fills the screen with it, CHROME ↗ opens the same
//     server in Chrome, for what Android's WebView does not offer (WebUSB, for an SDR receiver).
import { $, esc, toast } from './util.js';

const SOURCE = 'https://github.com/bilawalsidhu/gods-eye-view';
const NODE = 'https://nodejs.org/';
const STORE_SIDE = 'sharx.godseye.side';

let root = null;
let mode = null;            // 'desktop' (SHARX window) | 'browser' | 'phone'
let status = null;
let seq = 0;                // last log line received
let timer = null;
let native = null;          // the SHARX window can show God's Eye View over the stage: null (asking) | true | false
let shown = false;          // the window's (or the phone app's) view is on
let lastRect = '';
let viewState = '';         // what the view reported: loading | loaded | failed … | crashed | offline

const host = window.chrome?.webview;
const phone = () => window.SharxGodsEye;
const onPhone = () => mode === 'phone';
/** The view over the stage: the SHARX window's (desktop) or the phone app's. */
const surface = () => onPhone() || (mode === 'desktop' && native);
const el = (name) => root.querySelector(`[data-ge="${name}"]`);
const active = () => root?.classList.contains('active');
const store = {
  get(k) { try { return localStorage.getItem(k); } catch { return null; } },
  set(k, v) { try { localStorage.setItem(k, v); } catch { /* private mode */ } },
};

async function call(path, body) {
  let res;
  try {
    res = await fetch(`/api/godseye/${path}`, {
      method: body === undefined ? 'GET' : 'POST',
      headers: { Accept: 'application/json', ...(body === undefined ? {} : { 'Content-Type': 'application/json', 'X-Sharx-Action': '1' }) },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw new Error('Layanan aplikasi tidak dapat dihubungi.');
  }
  const data = await res.json().catch(() => null);
  if (!res.ok) throw new Error(data?.message || `HTTP ${res.status}`);
  return data;
}

const CREDIT = `<p class="ge-credit"><a href="${SOURCE}" target="_blank" rel="noopener">God's Eye View</a> © 2026 Bilawal Sidhu —
  lisensi <a href="${SOURCE}/blob/main/LICENSE" target="_blank" rel="noopener">MIT</a>. God's Eye View™ adalah merek dagang
  Metaversity LLC, dipakai berdasarkan lisensi oleh Halfpixel, Inc. SHARX menjalankan aplikasi resminya tanpa modifikasi
  dan tidak berafiliasi dengan proyek itu. Data tiap lapisan mengikuti ketentuan sumbernya
  (<a href="${SOURCE}/blob/main/DATA_SOURCES.md" target="_blank" rel="noopener">DATA_SOURCES.md</a>).</p>`;
const DISCLAIMER = `<p class="ge-warn"><b>Bukan alat keputusan investasi.</b> Menurut proyeknya sendiri, God's Eye View adalah
  visualisasi eksploratif data publik dan pihak ketiga: data bisa tertunda, tidak lengkap, dimodelkan, atau salah. Jangan
  dipakai untuk keputusan investasi, navigasi penerbangan/laut, keadaan darurat, atau keperluan keselamatan.</p>`;

// ------------------------------------------------------------------ layout

function build() {
  const where = onPhone()
    ? `di <b>HP ini sendiri</b>, tanpa PC: Node.js yang dibutuhkannya ada di dalam aplikasi SHARX`
    : 'di PC ini';
  root.innerHTML = `
    <div class="ge ${store.get(STORE_SIDE) === 'hidden' ? 'ge-collapsed' : ''}">
      <div class="panel ge-side">
        <div class="panel-head"><span class="diamond">◆</span> GOD'S EYE VIEW<span class="right"><span class="ge-chip" data-ge="chip">…</span></span></div>
        <div class="ge-body">
          <p class="ge-about">Globe 3D dunia nyata dari sinyal publik — pesawat, kapal, satelit, cuaca, kamera publik, radio, citra
            satelit terbaru — dengan asisten suara/chat AI-nya. Ini aplikasi resmi
            <a href="${SOURCE}" target="_blank" rel="noopener">God's Eye View</a> yang dijalankan apa adanya ${where}, jadi
            semua fiturnya sama persis dengan aslinya.</p>
          <div class="ge-actions" data-ge="actions">
            <button class="btn-primary" data-ge="install">PASANG</button>
            <button class="btn" data-ge="start">▶ JALANKAN</button>
            <button class="btn ge-stop" data-ge="stop">■ HENTIKAN</button>
            <button class="btn ge-stop" data-ge="cancel">BATALKAN</button>
          </div>
          <dl class="ge-facts" data-ge="facts"></dl>
          <div class="ge-note ge-advice" data-ge="advice"></div>
          ${onPhone() ? '' : `<details class="ge-sec" data-ge="lansec"><summary>BAGIKAN DI JARINGAN LOKAL <span data-ge="lanchip"></span></summary>
            <label class="ge-check"><input type="checkbox" data-ge="lan"> Bagikan God's Eye View di jaringan lokal</label>
            <div class="ge-note">⚠ Peringatan resmi God's Eye View: server yang terlihat di jaringan lokal <b>meminjamkan API key
              yang Anda simpan kepada siapa pun yang bisa menjangkaunya</b>. Ada batas per-IP untuk layanan berbayar, tetapi
              itu bukan batas biaya: pasang kuota dan peringatan anggaran di penyedia key. Provider Settings (POWER UP) tetap
              hanya bisa dipakai dari PC ini. Aktifkan hanya di Wi-Fi rumah yang Anda percaya; Windows bisa meminta izin
              firewall untuk Node.js (pilih jaringan Private).</div>
            <div class="ge-note" data-ge="laninfo"></div>
          </details>`}
          <ol class="ge-steps" data-ge="steps"></ol>
          ${DISCLAIMER}
          ${CREDIT}
          <div class="ge-logbox" data-ge="logbox">
            <div class="ge-logtitle">LOG PEMASANGAN &amp; SERVER</div>
            <pre class="ge-log" data-ge="log"></pre>
          </div>
        </div>
      </div>
      <div class="panel ge-main">
        <div class="panel-head"><button class="ge-toggle" data-ge="side" title="Tampilkan / sembunyikan pengaturan">☰</button>
          <span class="diamond">◆</span> GOD'S EYE VIEW <span class="sub" data-ge="where"></span>
          <span class="right"><button class="btn" data-ge="reload" title="Muat ulang God's Eye View">⟳ MUAT ULANG</button>
            ${onPhone()
              ? `<button class="btn" data-ge="full" hidden title="Tampilkan God's Eye View selayar penuh">⛶ LAYAR PENUH</button>
                 <button class="btn" data-ge="chrome" hidden title="Buka server di HP ini lewat Chrome">CHROME ↗</button>`
              : '<a class="btn" data-ge="open" target="_blank" rel="noopener" hidden title="Buka server yang sama di browser">BROWSER ↗</a>'}</span></div>
        <div class="ge-stage" data-ge="stage">
          <div class="ge-empty" data-ge="empty"></div>
        </div>
      </div>
    </div>`;

  el('install').addEventListener('click', () => act('install'));
  el('start').addEventListener('click', () => act('start'));
  el('stop').addEventListener('click', () => act('stop'));
  el('cancel').addEventListener('click', () => act('cancel'));
  el('reload').addEventListener('click', () => {
    if (onPhone()) {
      phone().reload();
      lastRect = ''; // shown again where it is, also after the app's view had stopped (crashed)
    } else if (mode === 'desktop' && native && shown) host.postMessage('godseye:reload');
    refresh();
  });
  el('side').addEventListener('click', () => {
    const box = root.querySelector('.ge');
    box.classList.toggle('ge-collapsed');
    store.set(STORE_SIDE, box.classList.contains('ge-collapsed') ? 'hidden' : 'shown');
    sync();
  });
  if (onPhone()) {
    el('chrome').addEventListener('click', () => status?.server?.url && phone().browser(status.server.url));
    el('full').addEventListener('click', () => { sync(); if (shown) phone().full(true); });
    return;
  }
  el('lan').addEventListener('change', async (e) => {
    const on = e.target.checked;
    if (on && !window.confirm('Bagikan God\'s Eye View ke jaringan lokal?\n\nSiapa pun di Wi-Fi ini bisa membukanya dan memakai '
      + 'API key yang tersimpan di God\'s Eye View. Lanjutkan hanya di jaringan yang Anda percaya.')) {
      e.target.checked = false;
      return;
    }
    e.target.disabled = true;
    try {
      const r = await call('lan', { enabled: on });
      toast('GOD\'S EYE', r.message);
    } catch (err) {
      toast('GOD\'S EYE', err.message);
    } finally {
      e.target.disabled = false;
      refresh();
    }
  });
}

async function act(path) {
  const buttons = root.querySelectorAll('.ge-actions button');
  buttons.forEach((b) => { b.disabled = true; });
  try {
    const r = await call(path, {});
    toast('GOD\'S EYE', r?.message || '');
  } catch (err) {
    toast('GOD\'S EYE', err.message);
  } finally {
    buttons.forEach((b) => { b.disabled = false; });
    refresh();
  }
}

function chip(text, cls) {
  const c = el('chip');
  c.textContent = text;
  c.className = `ge-chip ${cls || ''}`;
}

const when = (iso) => (iso ? new Date(iso).toLocaleString('id-ID', { hour12: false }) : '–');
const bare = (url) => (url || '').replace(/^http:\/\//, '').replace(/\/$/, '');

const STEPS_PC = (s) => [
  `<b>PASANG</b> (sekali, butuh Node.js 24 LTS): SHARX mengunduh God's Eye View resmi dari GitHub, menjalankan
   <code>npm ci</code> (dependensi persis dari package-lock, ±500 MB) lalu pemeriksaan resminya <code>npm run doctor</code>.`,
  `<b>JALANKAN</b>: servernya (<code>npm run dev</code>) berjalan hanya di PC ini (localhost:${s.port}) dan tampil di kanan,
   persis seperti di browser. Pertama kali, pilih Space Missions, Environmental, atau Explore Manually.`,
  `Tanpa key pun sudah jalan: citra satelit, pesawat, satelit, gempa, cuaca, kamera publik, radio, peluncuran. Untuk 3D
   fotorealistis, suara <b>GEV MIC</b>/CHAT, kapal, kebakaran, lalu lintas: klik chip <b>POWER UP</b> di pojok kanan bawah God's
   Eye View → tempel key → SAVE KEYS. Key disimpan God's Eye View sendiri di file .env foldernya, tidak dikirim ke SHARX.`,
  `Izin mikrofon dan lokasi diminta lewat dialog izin. Untuk SDR lewat USB, atau bila tampilan terasa berat, tekan
   <b>BROWSER ↗</b>: server yang sama terbuka di Chrome/Edge.`,
  `<b>PERBARUI</b> mengambil versi terbaru; key, cache (.gev-cache) dan log (.gev-logs) tetap. Menutup SHARX ikut menutup God's
   Eye View yang dijalankan dari tab ini.`,
];

const STEPS_PHONE = (s) => [
  `<b>PASANG</b> (sekali, butuh internet): HP mengunduh God's Eye View resmi dari GitHub, lalu <code>npm ci</code> memasang
   dependensinya persis dari package-lock (±160 MB diunduh, ±770 MB di penyimpanan HP) dan pemeriksaan resminya
   dijalankan. Semuanya memakai Node.js dan esbuild yang ada di dalam aplikasi.`,
  `<b>JALANKAN</b>: server God's Eye View (<code>npm run dev</code>) berjalan di HP ini (127.0.0.1:${s.port}) dan tampil
   di kanan, di dalam SHARX, persis seperti di browser. Pemuatan pertama bisa satu-dua menit. <b>⛶ LAYAR PENUH</b>
   memenuhi layar; tombol Kembali atau ⤡ KEMBALI KE TAB mengembalikannya ke sini. Berpindah tab hanya menyembunyikannya.`,
  `Tanpa key pun sudah jalan. Untuk 3D fotorealistis, suara/CHAT, kapal, kebakaran, lalu lintas: chip <b>POWER UP</b> di
   God's Eye View → tempel key → SAVE KEYS. Key disimpan God's Eye View di penyimpanan aplikasi, tidak dikirim ke SHARX.`,
  `Suara <b>GEV MIC</b> butuh key <b>OpenAI</b> atau <b>Gemini</b> (key Gemini yang sama dengan JARVIS juga bisa): POWER UP →
   GEMINI → tempel key → SAVE KEYS, lalu pilih penyedia <b>Gemini</b> di kartu suara God's Eye View. Tanpa key, GEV MIC
   menampilkan "Needs OPENAI_API_KEY". Mikrofon memakai izin mikrofon SHARX; selama GEV MIC merekam, mikrofon JARVIS
   dipinjamkan dan JARVIS mendengar lagi setelah GEV MIC dimatikan.`,
  `<b>CHROME ↗</b> membuka server yang sama di Chrome, untuk yang tidak ada di WebView aplikasi: SDR lewat USB-OTG (WebUSB),
   izin lokasi, dan menyimpan file ekspor adegan. Biarkan SHARX tetap berjalan selama memakai Chrome.`,
  `<b>■ HENTIKAN</b> bila tidak dipakai (globe 3D memakai baterai dan data). <b>PERBARUI</b> mengambil versi terbaru; key,
   cache dan log tetap.`,
];

function render(s) {
  const job = s.job;
  const installing = job?.state === 'running';
  const proc = s.process || {};
  const running = proc.state === 'running' || proc.state === 'stopping';
  const server = s.server || {};
  const online = server.state === 'online';
  const external = online && !running;
  const node = s.node || {};
  const noNode = node.level === 'missing' || node.level === 'error';

  el('install').textContent = s.installed ? 'PERBARUI' : 'PASANG';
  el('install').hidden = installing || running;
  el('cancel').hidden = !installing;
  el('start').hidden = installing || running || external || !s.installed;
  el('stop').hidden = !running;

  if (installing) chip(`MEMASANG · ${job.step.toUpperCase()}`, 'busy');
  else if (online) chip(external ? 'AKTIF · DI LUAR SHARX' : proc.lan ? 'AKTIF · DIBAGIKAN' : 'AKTIF', 'on');
  else if (running) chip('MEMULAI…', 'busy');
  else if (noNode) chip(onPhone() ? 'TIDAK BISA DI HP INI' : 'BUTUH NODE.JS', 'off');
  else if (s.installed) chip('SIAP', '');
  else chip('BELUM TERPASANG', 'off');

  const inst = s.install;
  const rows = [
    ['God\'s Eye View', inst ? `${inst.version ? `v${inst.version} · ` : ''}${inst.commit ? `commit ${inst.commit.slice(0, 7)} · ` : ''}${when(inst.installedAt)}${inst.setupOk ? '' : ' · pemasangan belum selesai'}` : 'belum terpasang'],
    ['Node.js', node.version ? `${node.version} — ${node.summary}` : node.summary || '…'],
    ...(onPhone() ? [['esbuild', s.runtime?.esbuild ? `${s.runtime.esbuild} (bawaan aplikasi)` : '–']] : []),
    ['Folder', s.folder],
    ['Proses', running ? `berjalan · pid ${proc.pid}${proc.lan ? ' · dibagikan di jaringan lokal' : ''}` : proc.state === 'exited' ? `berhenti (exit ${proc.exitCode ?? '?'}) · ${when(proc.exited)}` : external ? 'dijalankan di luar SHARX' : 'tidak berjalan'],
    ['Server', online ? bare(server.url) : server.state === 'other' ? (server.detail || `port ${s.port} dipakai program lain`) : 'belum aktif'],
  ];
  if (job?.state === 'failed' || job?.state === 'canceled') rows.splice(1, 0, ['Pemasangan', job.error || job.state]);
  el('facts').innerHTML = rows.map(([k, v]) => `<dt>${esc(k)}</dt><dd>${esc(v)}</dd>`).join('');
  el('advice').innerHTML = onPhone()
    ? (noNode ? `<b>God's Eye View tidak bisa berjalan di HP ini.</b> ${esc(node.advisory || node.summary || '')}` : '')
    : noNode
      ? `<b>Node.js dibutuhkan.</b> Pasang <b>Node.js 24 LTS</b> dari <a href="${NODE}" target="_blank" rel="noopener">nodejs.org</a>
         (biarkan "Add to PATH" tercentang), tutup lalu buka lagi SHARX, kemudian tekan PASANG. SHARX tidak memasang Node.js sendiri.`
      : node.advisory ? esc(node.advisory) : '';

  if (!onPhone()) {
    const lanBox = el('lan');
    if (document.activeElement !== lanBox && !lanBox.disabled) lanBox.checked = !!s.lan;
    el('lanchip').textContent = proc.lan && online ? '· AKTIF' : s.lan ? '· DIPILIH' : '';
    el('lanchip').className = proc.lan && online ? 'up' : '';
    el('laninfo').innerHTML = proc.lan && online && server.lanUrl
      ? `Alamat di jaringan lokal: <b>${esc(bare(server.lanUrl))}</b> (perangkat lain di Wi-Fi yang sama).`
      : s.lan ? 'Berlaku saat God\'s Eye View dijalankan dari tab ini.' : 'Mati: God\'s Eye View hanya bisa dibuka dari PC ini (bawaan God\'s Eye View).';
  }

  el('steps').innerHTML = (onPhone() ? STEPS_PHONE(s) : STEPS_PC(s)).map((t) => `<li>${t}</li>`).join('');

  if (s.log?.length) {
    const log = el('log');
    const stick = log.scrollTop + log.clientHeight >= log.scrollHeight - 8;
    log.textContent = (log.textContent ? `${log.textContent}\n` : '') + s.log.join('\n');
    if (log.textContent.length > 60000) log.textContent = log.textContent.slice(-50000);
    if (stick) log.scrollTop = log.scrollHeight;
  }
  seq = s.logSeq ?? seq;

  if (onPhone()) {
    el('chrome').hidden = !online;
    el('full').hidden = !online;
  } else {
    const open = el('open');
    open.hidden = !online;
    if (online) open.href = server.url;
  }
  const here = onPhone() ? 'di HP ini' : 'di PC ini';
  el('where').textContent = online ? `${external ? `${here}, dijalankan di luar SHARX` : here} · ${bare(server.url)}` : '';
  stage(s);
  sync();
}

function stage(s) {
  const box = el('empty');
  const installing = s.job?.state === 'running';
  const running = s.process?.state === 'running' || s.process?.state === 'stopping';
  const online = s.server?.state === 'online';
  const node = s.node || {};
  const noNode = node.level === 'missing' || node.level === 'error';
  if (online && surface()) {
    box.innerHTML = onPhone() && viewState === 'crashed'
      ? `<b>Android menghentikan tampilan God's Eye View</b> (memori tampilan web HP habis), jadi SHARX memuat ulang
         halamannya. Servernya tetap berjalan.<br>Tekan ⟳ MUAT ULANG untuk menampilkannya lagi, atau CHROME ↗.`
      : viewState.startsWith('failed') || viewState === 'crashed'
        ? `<b>God's Eye View tidak termuat (${esc(viewState.replace(/^failed ?/, '') || 'tampilan berhenti')}).</b><br>Tekan ⟳ MUAT ULANG.`
        : `<b>God's Eye View tampil di sini.</b><br><span class="dim">Tersembunyi sementara saat ${onPhone() ? '' : 'jendela atau '}menu
           SHARX menutupi area ini.</span>`;
    return;
  }
  if (online) {
    box.innerHTML = `<b>God's Eye View berjalan di ${esc(bare(s.server.url))}.</b>
      <p>God's Eye View menolak ditampilkan di dalam halaman lain (perlindungan resminya terhadap clickjacking), jadi di browser
      ia dibuka di tab sendiri. Di jendela aplikasi SHARX desktop ia tampil langsung di sini.</p>
      <a class="btn-primary ge-big" href="${esc(s.server.url)}" target="_blank" rel="noopener">BUKA GOD'S EYE VIEW ↗</a>`;
    return;
  }
  box.innerHTML = s.server?.state === 'other'
    ? `<b>${esc(s.server.detail || `Port ${s.port} dipakai program lain.`)}</b><br>Tutup program itu, lalu jalankan God's Eye View.`
    : running
      ? `<b>God's Eye View sedang dimulai…</b><br>Server Vite-nya siap dalam beberapa detik; pemuatan pertama bisa sampai
         ${onPhone() ? 'satu-dua menit di HP' : 'satu menit'}.`
      : installing
        ? `<b>Memasang God's Eye View…</b><br>Lihat log di kiri. Langkah sekarang: ${esc(s.job.step)}.`
        : noNode
          ? (onPhone()
            ? `<b>God's Eye View tidak bisa berjalan di HP ini.</b><br>${esc(node.advisory || node.summary || '')}`
            : `<b>Butuh Node.js 24 LTS.</b><br>Pasang dari <a href="${NODE}" target="_blank" rel="noopener">nodejs.org</a>, buka lagi SHARX, lalu tekan PASANG.`)
          : s.installed
            ? '<b>God\'s Eye View belum berjalan.</b><br>Tekan ▶ JALANKAN.'
            : `<b>God's Eye View belum terpasang.</b><br>Tekan PASANG (sekali${onPhone() ? '; butuh internet' : ''}).`;
}

// ------------------------------------------------------------------ the view over the stage (desktop window, phone app)

/** Whether something of SHARX (a menu, a dialog, the news assistant card) lies over the stage. Passing notices
 *  (toasts) stay behind the view. */
function covered(stageEl, r) {
  for (const fx of [0.06, 0.5, 0.94]) {
    for (const fy of [0.06, 0.5, 0.94]) {
      const hit = document.elementFromPoint(r.left + r.width * fx, r.top + r.height * fy);
      if (!hit) return true; // outside the window
      if (stageEl.contains(hit) || hit.closest('#toasts')) continue;
      return true;
    }
  }
  return false;
}

/** Shows the view over the stage, or hides it. Desktop: in device pixels of this page. Phone: as fractions of the
 *  page's visible area (pinch zoom and the app's A−/A+ zoom included), which the app turns into its own pixels. */
function sync() {
  if (!surface()) return;
  if (onPhone()) {
    const now = phone().state?.() || '';
    if (now !== viewState) {
      viewState = now;
      if (status) stage(status);
    }
  }
  const st = el('stage');
  const r = st.getBoundingClientRect();
  const want = status?.server?.state === 'online' && active() && document.visibilityState === 'visible'
    && r.width >= 80 && r.height >= 80 && !covered(st, r);
  if (!want) {
    if (shown) {
      if (onPhone()) phone().hide();
      else host.postMessage('godseye:hide');
    }
    shown = false;
    lastRect = '';
    return;
  }
  if (onPhone()) {
    const vv = window.visualViewport;
    const vw = vv?.width || window.innerWidth;
    const vh = vv?.height || window.innerHeight;
    const f = [(r.left - (vv?.offsetLeft || 0)) / vw, (r.top - (vv?.offsetTop || 0)) / vh, r.width / vw, r.height / vh]
      .map((v) => Math.round(v * 1e5) / 1e5);
    const rect = f.join(' ');
    if (!shown || rect !== lastRect) phone().show(status.server.url, ...f);
    shown = true;
    lastRect = rect;
    return;
  }
  const d = window.devicePixelRatio || 1;
  const rect = [Math.round(r.left * d), Math.round(r.top * d), Math.round(r.width * d), Math.round(r.height * d)].join(' ');
  if (!shown || rect !== lastRect) host.postMessage(`godseye:show ${rect}`);
  shown = true;
  lastRect = rect;
}

/** The view follows the stage: tab changes, layout, window size and zoom, and SHARX menus or dialogs over it. */
function watchStage() {
  new MutationObserver(sync).observe(root, { attributes: true, attributeFilter: ['class'] });
  window.addEventListener('resize', sync);
  window.addEventListener('hashchange', () => setTimeout(sync, 0));
  document.addEventListener('visibilitychange', sync);
  new ResizeObserver(sync).observe(el('stage'));
  if (onPhone()) {
    window.visualViewport?.addEventListener('resize', sync);
    window.visualViewport?.addEventListener('scroll', sync);
    document.addEventListener('scroll', sync, { capture: true, passive: true });
  }
  setInterval(() => { if (shown || active()) sync(); }, 250);
}

function watchSurface() {
  host.addEventListener('message', (e) => {
    if (typeof e.data !== 'string' || !e.data.startsWith('godseye:')) return;
    const [cmd, ...rest] = e.data.slice(8).split(' ');
    if (cmd === 'ok' && native === null) {
      native = true;
      if (status) render(status);
    } else if (cmd === 'state') {
      viewState = rest.join(' ');
      if (status) stage(status);
      if (viewState === 'offline') refresh();
    }
  });
  host.postMessage('godseye:hello');
  setTimeout(() => {
    if (native === null) {
      native = false; // an older SHARX window: God's Eye View opens in the browser
      if (status) render(status);
    }
  }, 2000);
  watchStage();
}

// ------------------------------------------------------------------ refresh

async function refresh() {
  clearTimeout(timer);
  timer = null;
  if (!active()) return;
  let delay = 4000;
  try {
    status = await call(`status?after=${seq}`);
    render(status);
    const busy = status.job?.state === 'running' || (status.process?.state === 'running' && status.server?.state !== 'online');
    delay = busy ? 1500 : 4000;
  } catch (err) {
    chip('ERROR', 'off');
    el('empty').innerHTML = `<b>${esc(err.message)}</b>`;
    delay = 8000;
  }
  if (active()) timer = setTimeout(refresh, delay);
}

export default {
  init() {
    root = $('#tab-godseye');
    mode = phone()?.available?.() ? 'phone' : host ? 'desktop' : 'browser';
    build();
    el('empty').innerHTML = '<b>Memuat…</b>';
    if (mode === 'desktop') watchSurface();
    else if (onPhone()) watchStage();
  },
  show() {
    refresh();
    sync();
  },
};
