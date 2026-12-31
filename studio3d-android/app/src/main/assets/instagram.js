// Kotak "Buat postingan baru" di instagram.com versi desktop.
(() => {
  if (window.studio3d) return;
  const { wait, text, all, said, until, off, attach, write, Stop, job, start } = window.studio3dKit;
  const login = () => location.pathname.startsWith('/accounts/login') || !!document.querySelector('input[name=username]') && !!document.querySelector('input[name=password]');
  const check = () => /^\/(challenge|auth_platform|accounts\/suspended)/.test(location.pathname);
  const box = () => all('[role=dialog]').pop();
  const input = () => document.querySelector('[role=dialog] input[type=file]') || document.querySelector('input[type=file][accept*=video]');
  const word = (...w) => said('[role=dialog] [role=button], [role=dialog] button', ...w);
  const next = () => word('Next', 'Berikutnya', 'Selanjutnya');
  const button = () => word('Share', 'Bagikan');
  const editor = () => all('[role=dialog] [contenteditable=true], [role=dialog] textarea')[0];
  const sign = (...names) => all('svg[aria-label], [aria-label]').find(e => names.includes((e.getAttribute('aria-label') || '').toLowerCase()));
  const press = e => (e.closest('a, button, [role=button], [role=link], [role=menuitem]') || e).click();

  /** Tawaran seperti notifikasi atau penjelasan Reels ditutup tanpa mengubah apa pun. */
  function clear() { const b = said('[role=dialog] button, [role=dialog] [role=button]', 'OK', 'Oke', 'Not Now', 'Not now', 'Lain Kali', 'Lain kali', 'Jangan Sekarang'); if (b) b.click(); }

  async function run(post) {
    if (!editor()) {
      if (!input()) {
        const make = await until(() => { clear(); return sign('new post', 'postingan baru', 'create', 'buat'); }, 60000); if (!make) throw new Stop('changed', 'Tombol Buat di Instagram tidak ditemukan');
        press(make); await wait(1200);
        const item = input() ? null : said('a, [role=link], [role=button], [role=menuitem], span', 'Post', 'Postingan'); if (item) press(item);
      }
      const from = await until(input, 20000); if (!from) throw new Stop('changed', 'Tempat unggah Instagram tidak ditemukan');
      await attach(from, post.url); job.note = 'Mengunggah';
      if (!await until(() => { clear(); return next(); }, 120000)) throw new Stop('changed', 'Instagram tidak menerima videonya');
      // Bawaannya memotong jadi kotak; video tegaknya dipertahankan utuh.
      const crop = sign('select crop', 'pilih potongan', 'pilih pangkas'); if (crop) { press(crop); await wait(900); const tall = said('[role=dialog] span, [role=dialog] [role=button]', '9:16') || said('[role=dialog] span, [role=dialog] [role=button]', 'Original', 'Asli'); if (tall) { press(tall); await wait(700); } }
      for (let n = 0; n < 4 && !editor() && !button(); n++) { const b = next(); if (b && !off(b)) b.click(); await until(() => editor() || button() || next(), 15000); await wait(1200); }
    }
    const field = await until(editor, 8000); if (!field) throw new Stop('changed', 'Kolom keterangan Instagram tidak ditemukan');
    if (field.tagName === 'TEXTAREA') { field.focus(); field.select(); document.execCommand('insertText', false, post.caption); await wait(600); if (!field.value.trim()) throw new Stop('changed', 'Keterangan video tidak bisa diisi di halaman Instagram'); }
    else await write(field, post.caption);
    if (!await until(() => { const b = button(); return b && !off(b); }, 60000)) throw new Stop('changed', 'Tombol Bagikan Instagram tidak ditemukan');
  }
  const done = () => /(reel|post|video)s? (has|have) been shared|(reel|postingan|video)( anda| kamu)? (telah|sudah) dibagikan/i.test(all('[role=dialog], [role=alert]').map(text).join(' '));
  const failed = () => /could ?n.t be shared|could not be shared|tidak (dapat|bisa) dibagikan|gagal dibagikan/i.test(all('[role=dialog], [role=alert]').map(text).join(' '));
  start({ name: 'Instagram', login, check, run, button, done, failed });
})();
