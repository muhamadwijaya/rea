// Alat bersama untuk mengisi halaman unggah TikTok, Instagram, dan Facebook dengan video milik pemilik ponsel ini.
// Hanya menyentuh yang dikenali. Login, verifikasi, dan apa pun yang tidak dikenali dikembalikan ke pemiliknya.
(() => {
  if (window.studio3dKit) return;
  const job = { state: 'idle', note: '' };
  const wait = ms => new Promise(r => setTimeout(r, ms));
  const shown = e => !!e && e.getClientRects().length > 0 && getComputedStyle(e).visibility !== 'hidden';
  const text = e => (e.innerText || e.textContent || '').trim();
  const all = (q, root = document) => [...root.querySelectorAll(q)].filter(shown);
  const said = (q, ...words) => all(q).find(e => words.some(w => text(e).toLowerCase() === w.toLowerCase()));
  class Stop extends Error { constructor(state, note) { super(note); this.state = state; } }
  let site = null;

  const captcha = () => all('[class*=captcha i], [id*=captcha i], iframe[src*=captcha i]').some(e => e.offsetWidth > 100 && e.offsetHeight > 60) || !!site.check?.();
  function guard() {
    if (site.login()) throw new Stop('login', `${site.name} meminta login lagi. Buka jendela ${site.name} di aplikasi lalu login`);
    if (captcha()) throw new Stop('check', `${site.name} meminta verifikasi. Buka jendela ${site.name} di aplikasi dan selesaikan sendiri`);
  }
  const until = async (find, ms) => { for (const end = Date.now() + ms; Date.now() < end; await wait(300)) { guard(); const x = find(); if (x) return x; } return null; };
  const off = b => b.disabled || b.getAttribute('aria-disabled') === 'true' || b.dataset.disabled === 'true';

  /** Memasukkan videonya ke tempat unggah seperti pemilik memilih berkasnya. */
  async function attach(input, url) {
    const r = await fetch(url); if (!r.ok) throw new Stop('changed', `Videonya tidak bisa dibaca halaman ${site.name}`);
    const box = new DataTransfer(); box.items.add(new File([await r.blob()], 'video.mp4', { type: 'video/mp4' }));
    input.files = box.files; input.dispatchEvent(new Event('input', { bubbles: true })); input.dispatchEvent(new Event('change', { bubbles: true }));
  }

  const flat = t => t.replace(/[\s\u200b\ufeff]+/g, ' ').trim();
  async function write(box, caption) {
    const want = flat(caption);
    for (let n = 0; n < 3; n++) {
      box.focus(); await wait(400); document.execCommand('selectAll'); await wait(300); document.execCommand('delete'); await wait(300);
      document.execCommand('insertText', false, want + ' '); await wait(900);
      if (flat(text(box)).startsWith(want.slice(0, 40))) { document.activeElement.blur(); return; }
    }
    throw new Stop('changed', `Keterangan video tidak bisa diisi di halaman ${site.name}`);
  }

  window.studio3dKit = { wait, shown, text, all, said, until, guard, off, attach, write, Stop, job,
    /** [s]: name, login(), run(post), button(), done(), sure (jawaban yang berarti terbitkan), dan bila ada check() serta failed(). */
    start(s) {
      site = s;
      window.studio3d = {
        job, done: s.done,
        /** Setelah pemilik login atau menyelesaikan verifikasi, pengisiannya boleh dimulai lagi. */
        again() { if ((job.state === 'login' || job.state === 'check') && !s.login() && !captcha()) { job.state = 'idle'; job.note = ''; } return job.state; },
        fill(post) { if (job.state !== 'idle') return; job.state = 'busy'; (async () => { guard(); await s.run(post); })().then(() => { job.state = 'ready'; job.note = ''; }, e => { job.state = e.state || 'changed'; job.note = e.state ? e.message : `Halaman ${s.name} berubah: ${e.message}`; }); },
        press() {
          const b = s.button(); if (job.state !== 'ready' || !b || off(b) || captcha() || s.login()) { job.state = 'untouched'; job.note = 'Tombol terbitnya belum bisa ditekan'; return; }
          job.state = 'pressed'; b.click();
          // Halamannya kadang bertanya sekali lagi. Hanya jawaban yang berarti terbitkan yang ditekan.
          (async () => { for (let n = 0; n < 200 && !s.done() && !s.failed?.(); n++) { await wait(500); const yes = s.sure && all('[role=dialog] button, [class*=modal i] button').find(b => s.sure.test(text(b))); if (yes) { yes.click(); await wait(1500); } } job.state = s.done() ? 'posted' : 'unsure'; })();
        },
      };
    },
  };
})();
