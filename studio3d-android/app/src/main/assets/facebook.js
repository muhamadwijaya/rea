// Halaman "Buat reel" di facebook.com versi desktop. Videonya terbit di profil atau Halaman yang sedang dipakai pemilik di jendela ini.
(() => {
  if (window.studio3d) return;
  const { wait, text, all, said, until, off, attach, write, Stop, job, start } = window.studio3dKit;
  const login = () => /^\/login/.test(location.pathname) || !!document.querySelector('input[name=email]') && !!document.querySelector('input[name=pass]');
  const check = () => /^\/(checkpoint|two_step_verification|two_factor)/.test(location.pathname);
  const named = (...w) => all('[role=button], button').find(e => w.some(x => [e.getAttribute('aria-label'), text(e)].some(t => (t || '').trim().toLowerCase() === x.toLowerCase())));
  const input = () => document.querySelector('input[type=file][accept*=video]') || document.querySelector('form input[type=file]');
  const next = () => named('Next', 'Berikutnya', 'Selanjutnya');
  const button = () => named('Publish', 'Post', 'Share now', 'Terbitkan', 'Posting', 'Bagikan sekarang');
  // Kolom komentar dan pencarian juga bisa ditulisi, jadi yang bertanda penjelasan reel didahulukan dan komentar dilewati.
  const editors = () => all('[contenteditable=true][role=textbox], [contenteditable=true]').filter(e => !/comment|komentar|message|pesan/i.test(e.getAttribute('aria-label') || ''));
  const hint = e => [e.getAttribute('aria-label'), e.getAttribute('aria-placeholder'), e.parentElement?.innerText].join(' ');
  const editor = () => editors().find(e => /describe|reel|deskripsi|jelaskan|ceritakan/i.test(hint(e))) || editors()[0];
  function clear() { const b = said('[role=dialog] [role=button], [role=dialog] button', 'Not now', 'Lain kali', 'Jangan sekarang', 'Got it', 'Mengerti'); if (b) b.click(); }

  async function run(post) {
    if (post.privacy === 'private') throw new Stop('changed', 'Draf hanya bisa disimpan lewat API resmi. Pilih Publik di tab Atur');
    if (!editor() && !next()) { const from = await until(() => { clear(); return input(); }, 60000); if (!from) throw new Stop('changed', 'Tempat unggah Facebook tidak ditemukan'); await attach(from, post.url); }
    job.note = 'Mengunggah';
    if (!await until(() => { clear(); const b = next(); return editor() || b && !off(b); }, 240000)) throw new Stop('changed', 'Facebook tidak menerima videonya');
    for (let n = 0; n < 4 && !editor(); n++) { const b = next(); if (b && !off(b)) b.click(); await until(() => editor() || next() && !off(next()), 60000); await wait(1200); }
    const field = await until(editor, 20000); if (!field) throw new Stop('changed', 'Kolom keterangan Facebook tidak ditemukan');
    await write(field, post.caption);
    // Susunan lain menaruh keterangan sebelum langkah terakhirnya.
    for (let n = 0; n < 3 && !button(); n++) { const b = next(); if (b && !off(b)) b.click(); await wait(1500); }
    if (!await until(() => { clear(); const b = button(); return b && !off(b); }, 480000)) throw new Stop('slow', 'Unggahan ke Facebook tidak selesai dalam 8 menit');
  }
  const words = () => all('[role=dialog], [role=alert], [role=status]').map(text).join(' ');
  const done = () => !/\/reels?\/create/.test(location.pathname) && !login() && !check() || /reel (has been|was|is being) (published|posted|shared|processed)|reel( anda| kamu)? (telah|sudah|sedang) (diterbitkan|diposting|dibagikan|diproses)/i.test(words());
  start({ name: 'Facebook', login, check, run, button, done, sure: /^(publish|post|terbitkan|posting)( now| anyway| sekarang)?$/i });
})();
