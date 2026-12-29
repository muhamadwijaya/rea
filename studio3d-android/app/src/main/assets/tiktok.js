// Mengisi halaman unggah TikTok Studio dengan video milik pemilik ponsel ini.
// Hanya menyentuh yang dikenali. Login, verifikasi, dan apa pun yang tidak dikenali dikembalikan ke pemiliknya.
(() => {
  if (window.studio3d) return;
  const job = { state: 'idle', note: '' };
  const wait = ms => new Promise(r => setTimeout(r, ms));
  const shown = e => !!e && e.getClientRects().length > 0 && getComputedStyle(e).visibility !== 'hidden';
  const text = e => (e.innerText || e.textContent || '').trim();
  const all = (q, root = document) => [...root.querySelectorAll(q)].filter(shown);
  const said = (q, ...words) => all(q).find(e => words.some(w => text(e).toLowerCase() === w.toLowerCase()));
  const until = async (find, ms) => { for (const end = Date.now() + ms; Date.now() < end; await wait(300)) { guard(); const x = find(); if (x) return x; } return null; };
  class Stop extends Error { constructor(state, note) { super(note); this.state = state; } }

  const login = () => location.pathname.includes('/login') || !!said('[role=dialog] h1, [role=dialog] h2, [role=dialog] [class*=title i]', 'Log in to TikTok', 'Login ke TikTok');
  const captcha = () => all('[class*=captcha i], [id*=captcha i], iframe[src*=captcha i]').some(e => e.offsetWidth > 100 && e.offsetHeight > 60);
  function guard() {
    if (login()) throw new Stop('login', 'TikTok meminta login lagi. Buka jendela TikTok di aplikasi lalu login');
    if (captcha()) throw new Stop('check', 'TikTok meminta verifikasi. Buka jendela TikTok di aplikasi dan selesaikan sendiri');
  }
  /** Tawaran dan panduan yang menutupi halaman ditutup dengan pilihan yang tidak mengubah apa pun. */
  function clear() { const b = said('[role=dialog] button, [class*=modal i] button, [class*=tutorial i] button, [class*=tooltip i] button', 'Got it', 'Mengerti', 'Not now', 'Lain kali', 'Cancel', 'Batal'); if (b) b.click(); return b; }

  const picker = () => document.querySelector('input[type=file][accept*=video], input[type=file]');
  const editor = () => all('[contenteditable=true]')[0];
  const button = () => all('button[data-e2e=post_video_button]')[0] || said('button', 'Post', 'Posting');
  const off = b => b.disabled || b.getAttribute('aria-disabled') === 'true' || b.dataset.disabled === 'true';

  async function attach(url) {
    const input = await until(picker, 60000); if (!input) throw new Stop('changed', 'Tempat unggah TikTok tidak ditemukan');
    if (editor()) return;
    const r = await fetch(url); if (!r.ok) throw new Stop('changed', 'Videonya tidak bisa dibaca halaman TikTok');
    const box = new DataTransfer(); box.items.add(new File([await r.blob()], 'video.mp4', { type: 'video/mp4' }));
    input.files = box.files; input.dispatchEvent(new Event('input', { bubbles: true })); input.dispatchEvent(new Event('change', { bubbles: true }));
  }

  const flat = t => t.replace(/[\s\u200b\ufeff]+/g, ' ').trim();
  async function write(caption) {
    const box = await until(() => { clear(); return editor(); }, 120000); if (!box) throw new Stop('changed', 'Kolom keterangan TikTok tidak ditemukan');
    const want = flat(caption);
    for (let n = 0; n < 3; n++) {
      box.focus(); await wait(400); document.execCommand('selectAll'); await wait(300); document.execCommand('delete'); await wait(300);
      document.execCommand('insertText', false, want + ' '); await wait(900);
      if (flat(text(box)).startsWith(want.slice(0, 40))) { document.activeElement.blur(); return; }
    }
    throw new Stop('changed', 'Keterangan video tidak bisa diisi di halaman TikTok');
  }

  const WHO = { public: ['Everyone', 'Semua orang'], private: ['Only you', 'Only me', 'Hanya Anda', 'Hanya saya'] };
  const LEVELS = [...WHO.public, ...WHO.private, 'Friends', 'Teman'];
  async function audience(privacy) {
    const now = () => all('[role=combobox], button[aria-haspopup=listbox], [class*=select i] button, [class*=select i] [role=button]').find(e => LEVELS.some(w => text(e).startsWith(w)));
    const want = WHO[privacy]; const is = e => e && want.some(w => text(e).startsWith(w));
    const box = await until(now, 8000); if (is(box)) return;
    if (box) { box.click(); const pick = await until(() => all('[role=option], [role=listbox] li, [class*=option i]').find(is), 5000); if (pick) { pick.click(); await wait(500); } }
    if (!is(now())) throw new Stop('changed', 'Pilihan siapa yang boleh menonton tidak ditemukan di halaman TikTok');
  }

  /** Sakelar terdekat dari tulisan yang memuat salah satu [words]. */
  function toggle(words) {
    for (const e of all('span, div, label, p').filter(e => e.children.length < 3 && words.some(w => text(e).toLowerCase().startsWith(w.toLowerCase())))) {
      for (let up = e, n = 0; up && n < 5; up = up.parentElement, n++) { const s = up.querySelector('[role=switch], input[type=checkbox]'); if (s) return s; }
    }
    return null;
  }
  const on = s => s.checked === true || s.getAttribute('aria-checked') === 'true' || s.dataset.state === 'checked';
  async function declare(words, why) {
    let s = toggle(words);
    if (!s) { const more = said('button, [role=button], span, div', 'Show more', 'Tampilkan lebih banyak', 'Selengkapnya'); if (more) more.click(); s = await until(() => toggle(words), 5000); }
    if (!s) throw new Stop('changed', why);
    if (!on(s)) { s.click(); await wait(700); const yes = said('[role=dialog] button, [class*=modal i] button', 'Turn on', 'Aktifkan'); if (yes) { yes.click(); await wait(700); } }
    if (!on(toggle(words) || s)) throw new Stop('changed', why);
  }

  async function run(post) {
    guard(); await attach(post.url); job.note = 'Mengunggah'; await write(post.caption); await audience(post.privacy);
    if (post.ai) await declare(['AI-generated content', 'Konten buatan AI', 'Konten yang dihasilkan AI'], 'Label konten buatan AI tidak bisa dinyalakan');
    if (post.ad) { await declare(['Disclose post content', 'Disclose video content', 'Ungkapkan konten'], 'Label iklan tidak bisa dinyalakan'); await declare(['Branded content', 'Konten bermerek'], 'Label konten bermerek tidak bisa dinyalakan'); }
    // Tombolnya baru hidup setelah videonya selesai diunggah.
    if (!await until(() => { clear(); const b = button(); return b && !off(b); }, 480000)) throw new Stop('slow', 'Unggahan ke TikTok tidak selesai dalam 8 menit');
  }

  const done = () => /\/tiktokstudio\/(content|posts)/.test(location.pathname) || all('[role=dialog], [class*=toast i], [class*=modal i]').some(e => /has been (uploaded|published|posted)|video (published|posted)|telah (diunggah|diposting|dipublikasikan)/i.test(text(e)));

  window.studio3d = {
    job, done,
    fill(post) { if (job.state !== 'idle') return; job.state = 'busy'; run(post).then(() => { job.state = 'ready'; job.note = ''; }, e => { job.state = e.state || 'changed'; job.note = e.state ? e.message : 'Halaman TikTok berubah: ' + e.message; }); },
    press() {
      const b = button(); if (job.state !== 'ready' || !b || off(b) || captcha() || login()) { job.state = 'untouched'; job.note = 'Tombol Post belum bisa ditekan'; return; }
      job.state = 'pressed'; b.click();
      // Pemeriksaan hak cipta yang belum selesai ditanyakan sekali lagi.
      (async () => { for (let n = 0; n < 200 && !done(); n++) { await wait(500); const yes = said('[role=dialog] button, [class*=modal i] button', 'Post now', 'Posting sekarang'); if (yes) yes.click(); } job.state = done() ? 'posted' : 'unsure'; })();
    },
  };
})();
