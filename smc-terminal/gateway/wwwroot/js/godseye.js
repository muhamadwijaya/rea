// GOD'S EYE tab: God's Eye View (Bilawal Sidhu, MIT; github.com/bilawalsidhu/gods-eye-view), the official app run
// unmodified, so every feature is its own.
//   desktop (the SHARX window): the gateway installs and runs it on this PC (/api/godseye/...), and the window shows it
//     in a browser view of its own over this tab's stage (godseye:show|hide|reload messages to MainForm). It is a
//     top-level page there, as in a browser tab: God's Eye View refuses to be framed by another page (X-Frame-Options
//     DENY, frame-ancestors 'none'), and its embed mode (?embed=1) shows the globe without its panels.
//   browser (start-browser): the same server, opened in a browser tab of its own (BUKA GOD'S EYE VIEW).
//   Android: God's Eye View needs Node.js, which the phone app does not have. The phone opens the PC's God's Eye View
//     over Wi-Fi (shared from the PC's GOD'S EYE tab) in a full-screen view of its own (SharxGodsEye, GodsEyeHooks.java).
import { $, esc, toast } from './util.js';

const SOURCE = 'https://github.com/bilawalsidhu/gods-eye-view';
const NODE = 'https://nodejs.org/';
const STORE_SIDE = 'sharx.godseye.side';
const STORE_PC = 'sharx.godseye.pc';
const PORT = 4173;

let root = null;
let mode = null;            // 'desktop' (SHARX window) | 'browser' | 'phone'
let status = null;
let seq = 0;                // last log line received
let timer = null;
let native = null;          // the SHARX window can show God's Eye View over the stage: null (asking) | true | false
let shown = false;          // the window's view is on
let lastRect = '';
let viewState = '';         // what the window's view reported: loading | loaded | failed … | crashed | offline

const host = window.chrome?.webview;
const phone = () => window.SharxGodsEye;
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

// ------------------------------------------------------------------ layout (desktop and browser)

function build() {
  root.innerHTML = `
    <div class="ge ${store.get(STORE_SIDE) === 'hidden' ? 'ge-collapsed' : ''}">
      <div class="panel ge-side">
        <div class="panel-head"><span class="diamond">◆</span> GOD'S EYE VIEW<span class="right"><span class="ge-chip" data-ge="chip">…</span></span></div>
        <div class="ge-body">
          <p class="ge-about">Globe 3D dunia nyata dari sinyal publik — pesawat, kapal, satelit, cuaca, kamera publik, radio, citra
            satelit terbaru — dengan asisten suara/chat AI-nya. Ini aplikasi resmi
            <a href="${SOURCE}" target="_blank" rel="noopener">God's Eye View</a> yang dijalankan apa adanya di PC ini, jadi
            semua fiturnya sama persis dengan aslinya.</p>
          <div class="ge-actions" data-ge="actions">
            <button class="btn-primary" data-ge="install">PASANG</button>
            <button class="btn" data-ge="start">▶ JALANKAN</button>
            <button class="btn ge-stop" data-ge="stop">■ HENTIKAN</button>
            <button class="btn ge-stop" data-ge="cancel">BATALKAN</button>
          </div>
          <dl class="ge-facts" data-ge="facts"></dl>
          <div class="ge-note ge-advice" data-ge="advice"></div>
          <details class="ge-sec" data-ge="lansec"><summary>BAGIKAN KE HP (WI-FI) <span data-ge="lanchip"></span></summary>
            <label class="ge-check"><input type="checkbox" data-ge="lan"> Bagikan God's Eye View di jaringan lokal</label>
            <div class="ge-note">⚠ Peringatan resmi God's Eye View: server yang terlihat di jaringan lokal <b>meminjamkan API key
              yang Anda simpan kepada siapa pun yang bisa menjangkaunya</b>. Ada batas per-IP untuk layanan berbayar, tetapi
              itu bukan batas biaya: pasang kuota dan peringatan anggaran di penyedia key. Provider Settings (POWER UP) tetap
              hanya bisa dipakai dari PC ini. Aktifkan hanya di Wi-Fi rumah yang Anda percaya; Windows bisa meminta izin
              firewall untuk Node.js (pilih jaringan Private).</div>
            <div class="ge-note" data-ge="laninfo"></div>
          </details>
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
            <a class="btn" data-ge="open" target="_blank" rel="noopener" hidden title="Buka server yang sama di browser">BROWSER ↗</a></span></div>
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
    if (mode === 'desktop' && native && shown) host.postMessage('godseye:reload');
    refresh();
  });
  el('side').addEventListener('click', () => {
    const box = root.querySelector('.ge');
    box.classList.toggle('ge-collapsed');
    store.set(STORE_SIDE, box.classList.contains('ge-collapsed') ? 'hidden' : 'shown');
    sync();
  });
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

function render(s) {
  const job = s.job;
  const installing = job?.state === 'running';
  const proc = s.process || {};
  const running = proc.state === 'running' || proc.state === 'stopping';
  const server = s.server || {};
  const online = server.state === 'online';
  const external = online && !running;
  const node = s.node || {};

  el('install').textContent = s.installed ? 'PERBARUI' : 'PASANG';
  el('install').hidden = installing || running;
  el('cancel').hidden = !installing;
  el('start').hidden = installing || running || external || !s.installed;
  el('stop').hidden = !running;

  if (installing) chip(`MEMASANG · ${job.step.toUpperCase()}`, 'busy');
  else if (online) chip(external ? 'AKTIF · DI LUAR SHARX' : proc.lan ? 'AKTIF · DIBAGIKAN' : 'AKTIF', 'on');
  else if (running) chip('MEMULAI…', 'busy');
  else if (node.level === 'missing' || node.level === 'error') chip('BUTUH NODE.JS', 'off');
  else if (s.installed) chip('SIAP', '');
  else chip('BELUM TERPASANG', 'off');

  const inst = s.install;
  const rows = [
    ['God\'s Eye View', inst ? `${inst.version ? `v${inst.version} · ` : ''}${inst.commit ? `commit ${inst.commit.slice(0, 7)} · ` : ''}${when(inst.installedAt)}${inst.setupOk ? '' : ' · pemasangan belum selesai'}` : 'belum terpasang'],
    ['Node.js', node.version ? `${node.version} — ${node.summary}` : node.summary || '…'],
    ['Folder', s.folder],
    ['Proses', running ? `berjalan · pid ${proc.pid}${proc.lan ? ' · dibagikan di jaringan lokal' : ''}` : proc.state === 'exited' ? `berhenti (exit ${proc.exitCode ?? '?'}) · ${when(proc.exited)}` : external ? 'dijalankan di luar SHARX' : 'tidak berjalan'],
    ['Server', online ? bare(server.url) : server.state === 'other' ? (server.detail || `port ${s.port} dipakai program lain`) : 'belum aktif'],
  ];
  if (job?.state === 'failed' || job?.state === 'canceled') rows.splice(1, 0, ['Pemasangan', job.error || job.state]);
  el('facts').innerHTML = rows.map(([k, v]) => `<dt>${esc(k)}</dt><dd>${esc(v)}</dd>`).join('');
  el('advice').innerHTML = node.level === 'missing' || node.level === 'error'
    ? `<b>Node.js dibutuhkan.</b> Pasang <b>Node.js 24 LTS</b> dari <a href="${NODE}" target="_blank" rel="noopener">nodejs.org</a>
       (biarkan "Add to PATH" tercentang), tutup lalu buka lagi SHARX, kemudian tekan PASANG. SHARX tidak memasang Node.js sendiri.`
    : node.advisory ? esc(node.advisory) : '';

  const lanBox = el('lan');
  if (document.activeElement !== lanBox && !lanBox.disabled) lanBox.checked = !!s.lan;
  el('lanchip').textContent = proc.lan && online ? '· AKTIF' : s.lan ? '· DIPILIH' : '';
  el('lanchip').className = proc.lan && online ? 'up' : '';
  el('laninfo').innerHTML = proc.lan && online && server.lanUrl
    ? `Alamat untuk HP: <b>${esc(bare(server.lanUrl))}</b> — isi di tab GOD'S EYE aplikasi SHARX Android (HP dan PC di Wi-Fi yang sama).`
    : s.lan ? 'Berlaku saat God\'s Eye View dijalankan dari tab ini.' : 'Mati: God\'s Eye View hanya bisa dibuka dari PC ini (bawaan God\'s Eye View).';

  el('steps').innerHTML = [
    `<b>PASANG</b> (sekali, butuh Node.js 24 LTS): SHARX mengunduh God's Eye View resmi dari GitHub, menjalankan
     <code>npm ci</code> (dependensi persis dari package-lock, ±500 MB) lalu pemeriksaan resminya <code>npm run doctor</code>.`,
    `<b>JALANKAN</b>: servernya (<code>npm run dev</code>) berjalan hanya di PC ini (localhost:${s.port}) dan tampil di kanan,
     persis seperti di browser. Pertama kali, pilih Space Missions, Environmental, atau Explore Manually.`,
    `Tanpa key pun sudah jalan: citra satelit, pesawat, satelit, gempa, cuaca, kamera publik, radio, peluncuran. Untuk 3D
     fotorealistis, suara <b>GEV MIC</b>/CHAT, kapal, kebakaran, lalu lintas: klik chip <b>POWER UP</b> di pojok kanan bawah God's
     Eye View → tempel key → SAVE KEYS. Key disimpan God's Eye View sendiri di file .env foldernya, tidak dikirim ke SHARX.`,
    `Izin mikrofon dan lokasi diminta lewat dialog izin. Untuk SDR lewat USB, atau bila tampilan terasa berat, tekan
     <b>BROWSER ↗</b>: server yang sama terbuka di Chrome/Edge.`,
    `<b>HP Android</b>: centang BAGIKAN KE HP di atas, lalu buka tab GOD'S EYE di aplikasi SHARX Android.`,
    `<b>PERBARUI</b> mengambil versi terbaru; key, cache (.gev-cache) dan log (.gev-logs) tetap. Menutup SHARX ikut menutup God's
     Eye View yang dijalankan dari tab ini.`,
  ].map((t) => `<li>${t}</li>`).join('');

  if (s.log?.length) {
    const log = el('log');
    const stick = log.scrollTop + log.clientHeight >= log.scrollHeight - 8;
    log.textContent = (log.textContent ? `${log.textContent}\n` : '') + s.log.join('\n');
    if (log.textContent.length > 60000) log.textContent = log.textContent.slice(-50000);
    if (stick) log.scrollTop = log.scrollHeight;
  }
  seq = s.logSeq ?? seq;

  const open = el('open');
  open.hidden = !online;
  if (online) open.href = server.url;
  el('where').textContent = online ? `${external ? 'di PC ini, dijalankan di luar SHARX' : 'di PC ini'} · ${bare(server.url)}` : '';
  stage(s);
  sync();
}

function stage(s) {
  const box = el('empty');
  const installing = s.job?.state === 'running';
  const running = s.process?.state === 'running' || s.process?.state === 'stopping';
  const online = s.server?.state === 'online';
  const node = s.node || {};
  if (online && mode === 'desktop' && native) {
    box.innerHTML = viewState.startsWith('failed') || viewState === 'crashed'
      ? `<b>God's Eye View tidak termuat (${esc(viewState.replace(/^failed ?/, '') || 'tampilan berhenti')}).</b><br>Tekan ⟳ MUAT ULANG.`
      : '<b>God\'s Eye View tampil di sini.</b><br><span class="dim">Tersembunyi sementara saat jendela atau menu SHARX menutupi area ini.</span>';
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
      ? '<b>God\'s Eye View sedang dimulai…</b><br>Server Vite-nya siap dalam beberapa detik; pemuatan pertama bisa sampai satu menit.'
      : installing
        ? `<b>Memasang God's Eye View…</b><br>Lihat log di kiri. Langkah sekarang: ${esc(s.job.step)}.`
        : node.level === 'missing' || node.level === 'error'
          ? `<b>Butuh Node.js 24 LTS.</b><br>Pasang dari <a href="${NODE}" target="_blank" rel="noopener">nodejs.org</a>, buka lagi SHARX, lalu tekan PASANG.`
          : s.installed
            ? '<b>God\'s Eye View belum berjalan.</b><br>Tekan ▶ JALANKAN.'
            : '<b>God\'s Eye View belum terpasang.</b><br>Tekan PASANG (sekali).';
}

// ------------------------------------------------------------------ the SHARX window's view (desktop)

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

/** Shows the window's view over the stage, in device pixels of this page, or hides it. */
function sync() {
  if (mode !== 'desktop' || !native) return;
  const st = el('stage');
  const r = st.getBoundingClientRect();
  const want = status?.server?.state === 'online' && active() && document.visibilityState === 'visible'
    && r.width >= 80 && r.height >= 80 && !covered(st, r);
  if (!want) {
    if (shown) host.postMessage('godseye:hide');
    shown = false;
    lastRect = '';
    return;
  }
  const d = window.devicePixelRatio || 1;
  const rect = [Math.round(r.left * d), Math.round(r.top * d), Math.round(r.width * d), Math.round(r.height * d)].join(' ');
  if (!shown || rect !== lastRect) host.postMessage(`godseye:show ${rect}`);
  shown = true;
  lastRect = rect;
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
  // the view follows the stage: tab changes, layout, window size and zoom, and SHARX menus or dialogs over it
  new MutationObserver(sync).observe(root, { attributes: true, attributeFilter: ['class'] });
  window.addEventListener('resize', sync);
  window.addEventListener('hashchange', () => setTimeout(sync, 0));
  document.addEventListener('visibilitychange', sync);
  new ResizeObserver(sync).observe(el('stage'));
  setInterval(() => { if (shown || active()) sync(); }, 250);
}

// ------------------------------------------------------------------ Android: the PC's God's Eye View over Wi-Fi

/** "192.168.1.5", "192.168.1.5:4173" or a pasted "http://192.168.1.5:4173/" → its URL; only addresses of a home
 *  network, a private VPN (100.64.0.0/10, e.g. Tailscale) or link-local. */
function pcUrl(text) {
  const m = /^(?:https?:\/\/)?(\d{1,3}(?:\.\d{1,3}){3})(?::(\d{1,5}))?\/?$/.exec(String(text || '').trim());
  if (!m) return null;
  const b = m[1].split('.').map(Number);
  const port = m[2] ? Number(m[2]) : PORT;
  if (b.some((x) => x > 255) || port < 1 || port > 65535) return null;
  const ok = b[0] === 10 || (b[0] === 172 && b[1] >= 16 && b[1] <= 31) || (b[0] === 192 && b[1] === 168)
    || (b[0] === 100 && b[1] >= 64 && b[1] <= 127) || (b[0] === 169 && b[1] === 254);
  return ok ? `http://${m[1]}:${port}/` : null;
}

function buildPhone() {
  root.innerHTML = `
    <div class="ge ge-phone">
      <div class="panel ge-side">
        <div class="panel-head"><span class="diamond">◆</span> GOD'S EYE VIEW<span class="right"><span class="ge-chip" data-ge="chip">HP</span></span></div>
        <div class="ge-body">
          <p class="ge-about">Globe 3D dunia nyata dari sinyal publik — pesawat, kapal, satelit, cuaca, kamera publik, radio — memakai
            aplikasi resmi <a href="${SOURCE}" target="_blank" rel="noopener">God's Eye View</a>. Aplikasi ini butuh Node.js, jadi
            berjalan di PC (tab GOD'S EYE di SHARX desktop); HP membuka God's Eye View di PC itu lewat Wi-Fi, layar penuh, dengan
            fitur yang sama.</p>
          <form class="ge-form" data-ge="pcform" autocomplete="off">
            <label>ALAMAT PC <input data-ge="pc" inputmode="url" placeholder="192.168.1.5:${PORT}" spellcheck="false"></label>
            <button class="btn-primary" type="submit">BUKA</button>
          </form>
          <div class="ge-note" data-ge="pcinfo"></div>
          <ol class="ge-steps">
            <li>Di PC: SHARX → tab <b>GOD'S EYE</b> → <b>PASANG</b> (sekali, butuh Node.js 24 LTS) → centang <b>BAGIKAN KE HP</b>
              → <b>JALANKAN</b>. Di sana tertulis <b>Alamat untuk HP</b>.</li>
            <li>HP dan PC di Wi-Fi yang sama; isi alamat itu di atas lalu tekan <b>BUKA</b>. Tombol ✕ TUTUP (atau Kembali)
              menutupnya lagi.</li>
            <li>Lewat Wi-Fi, browser HP hanya mengizinkan mikrofon (GEV MIC), lokasi, dan SDR USB di alamat aman, jadi tiga fitur
              itu dipakai dari PC; di HP gunakan <b>CHAT</b> (ketik) untuk bertanya ke AI-nya. Key diatur dari PC (POWER UP);
              God's Eye View tidak menerima pengaturan key dari perangkat lain.</li>
          </ol>
          ${DISCLAIMER}
          ${CREDIT}
        </div>
      </div>
    </div>`;
  const saved = store.get(STORE_PC);
  if (saved) el('pc').value = saved;
  el('pcform').addEventListener('submit', (e) => {
    e.preventDefault();
    openOnPhone();
  });
}

async function openOnPhone() {
  const url = pcUrl(el('pc').value);
  const info = el('pcinfo');
  if (!url) {
    info.innerHTML = '<b>Alamat tidak valid.</b> Isi alamat jaringan lokal PC, mis. 192.168.1.5:4173 (tertulis di tab GOD\'S EYE di PC).';
    return;
  }
  store.set(STORE_PC, bare(url));
  info.textContent = `Menghubungi ${bare(url)} …`;
  const ctl = new AbortController();
  const t = setTimeout(() => ctl.abort(), 6000);
  try {
    await fetch(url, { mode: 'no-cors', cache: 'no-store', signal: ctl.signal }); // reachability only (an opaque answer)
  } catch {
    info.innerHTML = `<b>PC ${esc(bare(url))} tidak menjawab.</b> Pastikan God's Eye View berjalan di PC dengan BAGIKAN KE HP
      aktif, HP dan PC di Wi-Fi yang sama, dan firewall Windows mengizinkan Node.js di jaringan Private.`;
    return;
  } finally {
    clearTimeout(t);
  }
  info.textContent = `Membuka God's Eye View di ${bare(url)} …`;
  phone().open(url);
}

// ------------------------------------------------------------------ refresh

async function refresh() {
  clearTimeout(timer);
  timer = null;
  if (!active() || mode === 'phone') return;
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
    if (phone()?.available?.()) {
      mode = 'phone';
      buildPhone();
      return;
    }
    mode = host ? 'desktop' : 'browser';
    build();
    el('empty').innerHTML = '<b>Memuat…</b>';
    if (host) watchSurface();
  },
  show() {
    refresh();
    sync();
  },
};
