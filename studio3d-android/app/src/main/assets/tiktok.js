// Halaman unggah TikTok Studio.
(() => {
  if (window.studio3d) return;
  const { wait, text, all, said, until, off, attach, write, Stop, job, start } = window.studio3dKit;
  /** Bagian halaman menurut tanda bawaan TikTok Studio, yang sama di semua bahasa. */
  const part = id => document.querySelector(`[data-e2e="${id}"]`);

  const login = () => location.pathname.includes('/login') || !!said('[role=dialog] h1, [role=dialog] h2, [role=dialog] [class*=title i]', 'Log in to TikTok', 'Login ke TikTok');
  /** Tawaran dan panduan yang menutupi halaman ditutup dengan pilihan yang tidak mengubah apa pun. */
  function clear() { const b = said('[role=dialog] button, [class*=modal i] button, [class*=tutorial i] button, [class*=tooltip i] button', 'Got it', 'Mengerti', 'Not now', 'Lain kali', 'Cancel', 'Batal'); if (b) b.click(); return b; }

  /** Tombol utama jendela tanya yang sedang terbuka. */
  const main = () => all('.TUXModal button.TUXButton--primary, .TUXModal button[data-type=primary], [role=dialog] button.TUXButton--primary, [role=dialog] button[data-type=primary]').pop();

  const picker = () => document.querySelector('input[type=file][accept*=video], input[type=file]');
  const editor = () => all('[data-e2e=caption_container] [contenteditable=true]')[0] || all('[contenteditable=true]')[0];
  const button = () => all('button[data-e2e=post_video_button]')[0] || said('button', 'Post', 'Posting');
  /** Tombol Post bisa hidup sebelum videonya selesai diunggah, jadi tanda selesainya ikut diperiksa. */
  function uploaded() {
    const s = part('upload_status_container')?.querySelector('.info-status'); if (!s) return true;
    if (/fail|error/i.test([...s.classList].filter(c => c !== 'info-status').join(' '))) throw new Stop('slow', 'Unggahan ke TikTok gagal di tengah jalan');
    return s.classList.contains('success');
  }

  /** Pemeriksaan isi yang masih berjalan ditunggu. Yang hasilnya bermasalah tidak diterbitkan diam-diam. */
  const checks = () => all('[data-e2e*=copyright i], [data-e2e*=content_check i], [class*=copyright i], [class*=content-check i]').map(text).join(' ');
  const WHO = { public: ['Everyone', 'Semua orang'], private: ['Only you', 'Only me', 'Hanya Anda', 'Hanya saya'] };
  const LEVELS = [...WHO.public, ...WHO.private, 'Friends', 'Teman'];
  async function audience(privacy) {
    const now = () => all('[data-e2e=video_visibility_container] [role=combobox]')[0] || all('[role=combobox], button[aria-haspopup=listbox], [class*=select i] button, [class*=select i] [role=button]').find(e => LEVELS.some(w => text(e).startsWith(w)));
    const want = WHO[privacy]; const is = e => e && want.some(w => text(e).startsWith(w));
    // Nilai pilihannya tetap walau bahasanya berbeda: 0 semua orang, 1 hanya saya.
    const code = e => (e.dataset.value || '').replace(/"/g, '') === (privacy === 'private' ? '1' : '0');
    const box = await until(now, 15000); if (is(box)) return;
    let known = false;
    if (box) { box.click(); const pick = await until(() => all('[role=option][data-value]').find(code) || all('[role=option], [role=listbox] li, [class*=option i]').find(is), 5000); if (pick) { known = code(pick); pick.click(); await wait(500); } }
    if (!known && !is(now())) throw new Stop('changed', 'Pilihan siapa yang boleh menonton tidak ditemukan di halaman TikTok');
  }

  /** Sakelar di bagian [id], atau yang terdekat dari tulisan yang memuat salah satu [words]. */
  function toggle(words, id) {
    const own = id && part(id)?.querySelector('[role=switch], input[type=checkbox]'); if (own) return own;
    for (const e of all('span, div, label, p').filter(e => e.children.length < 3 && words.some(w => text(e).toLowerCase().startsWith(w.toLowerCase())))) {
      for (let up = e, n = 0; up && n < 5; up = up.parentElement, n++) { const s = up.querySelector('[role=switch], input[type=checkbox]'); if (s) return s; }
    }
    return null;
  }
  const on = s => s.checked === true || s.getAttribute('aria-checked') === 'true' || s.dataset.state === 'checked';
  async function declare(words, why, id) {
    const fold = part('advanced_settings_container'); if (fold?.classList.contains('collapsed')) { fold.querySelector('.more-btn')?.click(); await wait(800); }
    let s = toggle(words, id);
    if (!s) { const more = said('button, [role=button], span, div', 'Show more', 'Tampilkan lebih banyak', 'Selengkapnya'); if (more) more.click(); s = await until(() => toggle(words, id), 5000); }
    if (!s) throw new Stop('changed', why);
    if (!on(s)) { s.click(); await wait(700); const yes = said('[role=dialog] button, [class*=modal i] button', 'Turn on', 'Aktifkan') || main(); if (yes) { yes.click(); await wait(700); } }
    if (!on(toggle(words, id) || s)) throw new Stop('changed', why);
  }

  async function run(post) {
    const input = await until(picker, 60000); if (!input) throw new Stop('changed', 'Tempat unggah TikTok tidak ditemukan');
    if (!editor()) await attach(input, post.url);
    job.note = 'Mengunggah';
    const box = await until(() => { clear(); return editor(); }, 120000); if (!box) throw new Stop('changed', 'Kolom keterangan TikTok tidak ditemukan');
    await write(box, post.caption); await audience(post.privacy);
    if (post.ai) await declare(['AI-generated content', 'Konten buatan AI', 'Konten yang dihasilkan AI'], 'Label konten buatan AI tidak bisa dinyalakan', 'aigc_container');
    if (post.ad) { await declare(['Disclose post content', 'Disclose video content', 'Ungkapkan konten'], 'Label iklan tidak bisa dinyalakan', 'disclose_content_container'); await declare(['Branded content', 'Konten bermerek'], 'Label konten bermerek tidak bisa dinyalakan'); }
    // Tombolnya baru hidup setelah videonya selesai diunggah.
    if (!await until(() => { clear(); const b = button(); return b && !off(b) && uploaded(); }, 480000)) throw new Stop('slow', 'Unggahan ke TikTok tidak selesai dalam 8 menit');
    // Diterbitkan sebelum pemeriksaan isinya selesai, videonya bisa tertahan tanpa penonton.
    await until(() => !/checking|check in progress|sedang diperiksa/i.test(checks()), 180000);
    if (/issues? (found|detected)|masalah ditemukan/i.test(checks())) throw new Stop('issue', 'TikTok menemukan masalah pada isi videonya sebelum terbit. Buka jendela TikTok di aplikasi untuk membaca sebabnya');
  }

  const done = () => /\/tiktokstudio\/(content|posts)/.test(location.pathname) || all('[role=dialog], [class*=toast i], [class*=modal i]').some(e => /has been (uploaded|published|posted)|video (published|posted)|telah (diunggah|diposting|dipublikasikan)/i.test(text(e)));

  start({ name: 'TikTok', login, run, button, done, sure: /^(post|publish|continue to post|posting|terbitkan|tetap posting)( now| anyway| sekarang)?$/i });
})();
