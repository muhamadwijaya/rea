// Menguji assets/instagram.js dan assets/facebook.js pada halaman tiruan. Jalankan: node app/src/test/tiktok/meta.cjs
// Tiruannya disusun dari langkah yang ditulis di panduan pengguna, bukan salinan halaman aslinya.
const { chromium } = require('playwright'); const fs = require('fs'); const path = require('path'); const assert = require('assert');
const js = n => ['web', n].map(x => fs.readFileSync(path.join(__dirname, `../../main/assets/${x}.js`), 'utf8')).join('\n');
const B = (t, id = '') => `<div role=button id="${id}" tabindex=0 style="padding:4px">${t}</div>`;

/** Instagram: tombol Buat, submenu, kotak unggah, penjelasan Reels, potongan, dua kali Next, keterangan, Share. */
const instagram = o => `<!doctype html><body><nav><a href="#" id=make><svg aria-label="${o.id ? 'Postingan baru' : 'New post'}" width=24 height=24></svg></a><div id=menu></div></nav><div id=root></div>
${o.challenge ? '' : ''}<script>const o=${JSON.stringify(o)}; window.shares=0; window.log=[]; const B=${B.toString()};
const T=o.id?{next:'Berikutnya',share:'Bagikan',post:'Postingan',done:'Reel Anda telah dibagikan.'}:{next:'Next',share:'Share',post:'Post',done:'Your reel has been shared.'};
make.onclick=e=>{ e.preventDefault(); menu.innerHTML='<a role=link href="#" id=mk><span>'+T.post+'</span></a><a role=link href="#"><span>Live video</span></a>'; mk.onclick=e=>{ e.preventDefault(); menu.innerHTML=''; pick(); } };
const show=h=>{ root.innerHTML='<div role=dialog>'+h+'</div>' };
function pick(){ show('<h1>Create new post</h1><form><input type=file accept="image/jpeg,video/mp4" style="display:none"></form>'+B('Select from computer')); root.querySelector('input').onchange=e=>{ const f=e.target.files[0]; log.push([f.name,f.type,f.size]); setTimeout(crop,600) } }
function crop(){ show('<h1>Crop</h1>'+B(T.next,'n')+'<button id=sel><svg aria-label="Select crop" width=20 height=20></svg></button><div id=ratios></div><div role=dialog id=tip>Video posts are now shared as reels<button>OK</button></div>'); tip.querySelector('button').onclick=()=>tip.remove();
 sel.onclick=()=>{ ratios.innerHTML=['Original','1:1','9:16'].map(t=>'<div role=button><span>'+t+'</span></div>').join(''); ratios.querySelectorAll('div').forEach(x=>x.onclick=()=>log.push(['ratio',x.innerText.trim()])) }; n.onclick=edit }
function edit(){ show('<h1>Edit</h1>'+B(T.next,'n')); n.onclick=()=>setTimeout(last,400) }
function last(){ show('<h1>New reel</h1>'+(o.nocap?'':'<div id=cap contenteditable=true role=textbox aria-label="Write a caption..." style="min-height:20px;width:300px"></div>')+B(T.share,'s')); s.onclick=()=>{ shares++; show('<p>Sharing</p>'); setTimeout(()=>show(o.fail?'<p>Your post could not be shared. Please try again.</p>':'<h1>Reel shared</h1><p>'+T.done+'</p>'),900) } }
</script>`;

/** Facebook: tempat unggah, Next dua kali, keterangan, Publish. [early]: keterangannya sebelum Next. */
const facebook = o => `<!doctype html><body><div contenteditable=true role=textbox aria-label="Write a comment" style="width:200px;height:20px"></div><form id=f><input type=file accept="video/*" style="display:none"><div id=root></div></form><script>const o=${JSON.stringify(o)}; window.posts=0; window.log=[]; const B=${B.toString()};
const field='<div id=cap contenteditable=true role=textbox aria-label="Describe your reel..." style="min-height:20px;width:300px"></div>';
f.querySelector('input').onchange=e=>{ const x=e.target.files[0]; log.push([x.name,x.type,x.size]); root.innerHTML=(o.early?field:'')+B('Next','n'); n.setAttribute('aria-disabled','true'); setTimeout(()=>n.removeAttribute('aria-disabled'),900);
 n.onclick=()=>{ if(n.getAttribute('aria-disabled')) { log.push(['mati']); return } root.innerHTML='<p>Edit reel</p>'+B('Next','n'); n.onclick=()=>{ const t=window.saved||''; root.innerHTML=(o.early?'<p>'+t+'</p>':field)+'<div role=button aria-label="Publish" id=p aria-disabled=true style="width:40px;height:20px">Publish</div>'; setTimeout(()=>p.setAttribute('aria-disabled','false'),1200); p.onclick=()=>{ posts++; history.pushState({},'','/reel/?s=tab') } } } };
root.addEventListener('input',()=>{ window.saved=window.cap?.innerText });
</script>`;

const sites = { instagram: { body: instagram, home: 'https://www.instagram.com/' }, facebook: { body: facebook, home: 'https://www.facebook.com/reels/create/' } };
const CAPTION = 'Kenapa laut asin?\n\n#laut #fakta';
(async () => {
  const browser = await chromium.launch();
  const run = async (name, o = {}, post = {}, at) => {
    const s = sites[name]; const p = await browser.newPage(); const url = at || s.home;
    await p.route('**/*', r => r.request().url().includes('studio3d-video') ? r.fulfill({ contentType: 'video/mp4', body: Buffer.alloc(5000, 1) }) : r.fulfill({ contentType: 'text/html', body: o.html || s.body(o) }));
    await p.goto(url); await p.evaluate(js(name));
    await p.evaluate(x => studio3d.fill(x), { url: new URL('/studio3d-video.mp4', url).href, caption: CAPTION, privacy: 'public', ai: true, ...post });
    await p.waitForFunction(() => studio3d.job.state !== 'busy', null, { timeout: 45000 });
    return { p, job: await p.evaluate(() => ({ ...studio3d.job })) };
  };
  const press = async (p, want) => { await p.evaluate(() => studio3d.press()); await p.waitForFunction(w => studio3d.job.state === w, want, { timeout: 15000 }); };
  const cases = {
    async instagram_terbit() { const { p, job } = await run('instagram'); assert.equal(job.state, 'ready', job.note); assert.deepEqual(await p.evaluate(() => log), [['video.mp4', 'video/mp4', 5000], ['ratio', '9:16']]);
      assert.match(await p.evaluate(() => cap.innerText), /^Kenapa laut asin\? #laut #fakta/); assert.equal(await p.evaluate(() => shares), 0, 'belum menekan apa pun'); await press(p, 'posted'); await p.evaluate(() => studio3d.press()); assert.equal(await p.evaluate(() => shares), 1); },
    async instagram_bahasa_indonesia() { const { p, job } = await run('instagram', { id: true }); assert.equal(job.state, 'ready', job.note); await press(p, 'posted'); },
    async instagram_gagal_bukan_terbit() { const { p } = await run('instagram', { fail: true }); await press(p, 'unsure'); },
    async instagram_kolom_hilang() { const { p, job } = await run('instagram', { nocap: true }); assert.equal(job.state, 'changed'); await p.evaluate(() => studio3d.press()); assert.deepEqual(await p.evaluate(() => [studio3d.job.state, shares]), ['untouched', 0]); },
    async instagram_login() { const { job } = await run('instagram', {}, {}, 'https://www.instagram.com/accounts/login/'); assert.equal(job.state, 'login'); },
    async instagram_verifikasi() { const { job } = await run('instagram', {}, {}, 'https://www.instagram.com/challenge/abc/'); assert.equal(job.state, 'check'); },
    async facebook_terbit() { const { p, job } = await run('facebook'); assert.equal(job.state, 'ready', job.note); assert.deepEqual(await p.evaluate(() => log), [['video.mp4', 'video/mp4', 5000]], 'Next yang mati tidak ditekan');
      assert.match(await p.evaluate(() => cap.innerText), /^Kenapa laut asin/); assert.equal(await p.evaluate(() => posts), 0); await press(p, 'posted'); assert.equal(await p.evaluate(() => posts), 1); },
    async facebook_keterangan_di_depan() { const { p, job } = await run('facebook', { early: true }); assert.equal(job.state, 'ready', job.note); assert.match(await p.evaluate(() => root.innerText), /Kenapa laut asin/); await press(p, 'posted'); },
    async facebook_login_dan_periksa() { assert.equal((await run('facebook', {}, {}, 'https://www.facebook.com/login/?next=x')).job.state, 'login'); assert.equal((await run('facebook', {}, {}, 'https://www.facebook.com/checkpoint/1')).job.state, 'check'); },
    async facebook_draf() { assert.equal((await run('facebook', {}, { privacy: 'private' })).job.state, 'changed'); },
  };
  const out = await Promise.allSettled(Object.entries(cases).map(async ([n, f]) => { try { await f(); console.log('ok   ' + n) } catch (e) { console.log('GAGAL ' + n + ': ' + e.message); throw e } }));
  await browser.close(); process.exit(out.some(x => x.status === 'rejected') ? 1 : 0);
})();
