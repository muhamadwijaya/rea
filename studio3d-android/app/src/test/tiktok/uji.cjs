// Menguji assets/tiktok.js pada tiruan halaman unggah TikTok Studio. Jalankan: node app/src/test/tiktok/uji.cjs
const { chromium } = require('playwright'); const fs = require('fs'); const path = require('path'); const assert = require('assert');
const script = ['web', 'tiktok'].map(n => fs.readFileSync(path.join(__dirname, `../../main/assets/${n}.js`), 'utf8')).join('\n');
const page = o => `<!doctype html><body><h1>Upload</h1>${o.captcha ? '<div class="captcha_verify_container" style="width:300px;height:200px">Verify</div>' : ''}
<input type=file accept="video/*" style="display:none"><div id=form></div><script>
const o=${JSON.stringify(o)}; window.posts=0; window.log=[];
document.querySelector('input').addEventListener('change', e => { const f=e.target.files[0]; log.push(['file',f.name,f.type,f.size]);
 form.innerHTML=\`<div role=dialog id=tip><p>Turn on automatic content checks?</p><button onclick="tip.remove()">Cancel</button><button onclick="log.push(['checks']);tip.remove()">Turn on</button></div>
 <div id=cap contenteditable=true style="min-height:20px;width:300px">video.mp4</div>
 <div><span>Who can watch this video</span><button role=combobox id=who>\${o.who||'Everyone'}</button><div id=list></div></div>
 <div id=more>Show more</div><div id=extra></div><button data-e2e=post_video_button id=post aria-disabled=true>Post</button>\`;
 who.onclick=()=>{ list.innerHTML='<div role=listbox>'+['Everyone','Friends','Only you'].map(t=>'<div role=option>'+t+'</div>').join('')+'</div>'; list.querySelectorAll('[role=option]').forEach(x=>x.onclick=()=>{who.textContent=x.textContent;list.innerHTML=''}) };
 const sw=(id,t)=>o.missing===id?'':'<div><div><span>'+t+'</span></div><div><button role=switch aria-checked=false id='+id+' style="width:30px;height:16px"></button></div></div>';
 more.onclick=()=>{ more.remove(); extra.innerHTML=sw('ai','AI-generated content')+sw('ad','Disclose post content')+'<div id=brand></div>';
  extra.querySelectorAll('[role=switch]').forEach(b=>b.onclick=()=>{ b.setAttribute('aria-checked', b.getAttribute('aria-checked')!=='true'); if(b.id==='ad') brand.innerHTML='<label><input type=checkbox id=bc><span>Branded content</span></label>' }) };
 setTimeout(()=>post.setAttribute('aria-disabled','false'), 1500);
 post.onclick=()=>{ posts++; if(o.ask){ form.insertAdjacentHTML('beforeend','<div role=dialog id=ask>Continue to post?<button>Post now</button></div>'); ask.querySelector('button').onclick=()=>history.pushState({},'','/tiktokstudio/content') } else if(!o.silent) history.pushState({},'','/tiktokstudio/content') };
});</script>`;
(async () => {
  const browser = await chromium.launch();
  const run = async (o, post = {}) => {
    const p = await browser.newPage();
    await p.route('**/*', r => r.request().url().includes('studio3d-video') ? r.fulfill({ contentType: 'video/mp4', body: Buffer.alloc(5000, 1) }) : r.fulfill({ contentType: 'text/html', body: o.studio ? studio(o) : page(o) }));
    await p.goto(o.login ? 'https://www.tiktok.com/login?x' : 'https://www.tiktok.com/tiktokstudio/upload?lang=en'); await p.evaluate(script);
    await p.evaluate(x => studio3d.fill(x), { url: 'https://www.tiktok.com/studio3d-video.mp4', caption: 'Kenapa laut asin?\n\nModel 3D: "Ikan" oleh A\n\n#laut #fakta', privacy: 'public', ai: true, ad: false, ...post });
    await p.waitForFunction(() => studio3d.job.state !== 'busy', null, { timeout: 40000 });
    const before = await p.evaluate(() => ({ ...studio3d.job, posts, log: window.log, cap: window.cap?.innerText, who: window.who?.textContent, ai: window.ai?.getAttribute('aria-checked'), ad: window.ad?.getAttribute('aria-checked'), brand: window.bc?.checked }));
    return { p, before };
  };
  /** Susunan dan tanda bagian seperti TikTok Studio, dengan tulisan bahasa lain: tidak boleh bergantung pada kata. */
  const studio = o => `<!doctype html><body><div data-e2e=select_video_container><input type=file accept="video/*" style="display:none"></div><div id=form></div><script>
const o=${JSON.stringify(o)}; window.posts=0; window.early=0; let sent=false;
document.querySelector('input').onchange=()=>{ form.innerHTML=\`<div data-e2e=upload_status_container><div class="info-status">x</div></div><div data-e2e=caption_container><div id=cap contenteditable=true style="min-height:20px;width:300px">video</div></div>
 <div data-e2e=video_visibility_container><button role=combobox id=who>所有人</button><div id=list></div></div>
 <div data-e2e=advanced_settings_container class=collapsed id=adv><div class=more-btn>显示更多</div></div>
 <div data-e2e=aigc_container id=box style="display:none"><span>AI 生成的内容</span><div class=Switch__content style="width:30px;height:16px"><input type=checkbox role=switch id=ai style="opacity:0"></div></div>
 <button data-e2e=post_video_button id=post aria-disabled=false>发布</button>\`;
 who.onclick=()=>{ list.innerHTML=['0','2','1'].map(v=>\`<div role=option data-value='"\${v}"'>v\${v}</div>\`).join(''); list.querySelectorAll('div').forEach(x=>x.onclick=()=>{ who.textContent='pilih'+x.dataset.value.replace(/"/g,''); list.innerHTML='' }) };
 adv.firstElementChild.onclick=()=>{ adv.classList.remove('collapsed'); box.style.display='' };
 ai.onclick=e=>{ if(ai.dataset.ok) return; e.preventDefault(); form.insertAdjacentHTML('beforeend','<div class=TUXModal role=dialog id=ask><button class=TUXButton--secondary>取消</button><button class=TUXButton--primary>开启</button></div>'); ask.lastElementChild.onclick=()=>{ ask.remove(); ai.dataset.ok=1; setTimeout(()=>{ai.checked=true}) } };
 setTimeout(()=>{ sent=true; if(!o.gagal) form.querySelector('.info-status').classList.add('success'); else form.querySelector('.info-status').classList.add('failed') }, 6000);
 post.onclick=()=>{ if(!sent) early++; posts++; form.insertAdjacentHTML('beforeend','<div class=TUXModal role=dialog id=sure><button>Cancel</button><button>Post anyway</button></div>'); sure.lastElementChild.onclick=()=>history.pushState({},'','/tiktokstudio/content') };
}</script>`;
  const cases = {
    async susunan_asli() { const { p, before: b } = await run({ studio: true }, { privacy: 'private' }); assert.equal(b.state, 'ready', JSON.stringify(b)); assert.equal(b.who, 'pilih1'); assert.equal(await p.evaluate(() => ai.checked), true);
      await p.evaluate(() => studio3d.press()); await p.waitForFunction(() => studio3d.job.state === 'posted'); assert.deepEqual(await p.evaluate(() => [posts, early]), [1, 0], 'menunggu unggahan selesai lalu menekan sekali'); },
    async unggahan_gagal() { const { before: b } = await run({ studio: true, gagal: true }); assert.equal(b.state, 'slow'); assert.equal(b.posts, 0); },
    async lanjut_setelah_verifikasi() { const { p, before: b } = await run({ captcha: true }); assert.equal(b.state, 'check'); assert.equal(await p.evaluate(() => studio3d.again()), 'check', 'verifikasinya belum selesai');
      await p.evaluate(() => document.querySelector('.captcha_verify_container').remove()); assert.equal(await p.evaluate(() => studio3d.again()), 'idle');
      await p.evaluate(() => studio3d.fill({ url: 'https://www.tiktok.com/studio3d-video.mp4', caption: 'Kenapa', privacy: 'public', ai: true })); await p.waitForFunction(() => studio3d.job.state === 'ready', null, { timeout: 20000 }); },
    async publik() { const { p, before: b } = await run({}); assert.equal(b.state, 'ready', JSON.stringify(b)); assert.equal(b.posts, 0, 'belum menekan apa pun'); assert.deepEqual(b.log, [['file', 'video.mp4', 'video/mp4', 5000]]); assert.equal(b.cap.trim(), 'Kenapa laut asin? Model 3D: "Ikan" oleh A #laut #fakta'); assert.equal(b.ai, 'true'); assert.equal(b.ad, 'false');
      await p.evaluate(() => studio3d.press()); await p.waitForFunction(() => studio3d.job.state === 'posted'); await p.evaluate(() => studio3d.press()); assert.equal(await p.evaluate(() => posts), 1, 'sekali saja'); },
    async pribadi_dan_iklan() { const { before: b } = await run({}, { privacy: 'private', ad: true }); assert.equal(b.state, 'ready', JSON.stringify(b)); assert.equal(b.who, 'Only you'); assert.equal(b.ad, 'true'); assert.equal(b.brand, true); },
    async ditanya_lagi() { const { p } = await run({ ask: true }); await p.evaluate(() => studio3d.press()); await p.waitForFunction(() => studio3d.job.state === 'posted'); assert.equal(await p.evaluate(() => posts), 1); },
    async label_ai_hilang() { const { p, before: b } = await run({ missing: 'ai' }); assert.equal(b.state, 'changed'); assert.match(b.note, /Label konten buatan AI/); await p.evaluate(() => studio3d.press()); assert.deepEqual(await p.evaluate(() => [studio3d.job.state, posts]), ['untouched', 0]); },
    async verifikasi() { const { before: b } = await run({ captcha: true }); assert.equal(b.state, 'check'); assert.equal(b.log.length, 0); },
    async login() { const { before: b } = await run({ login: true }); assert.equal(b.state, 'login'); },
  };
  const out = await Promise.allSettled(Object.entries(cases).map(async ([n, f]) => { try { await f(); console.log('ok   ' + n) } catch (e) { console.log('GAGAL ' + n + ': ' + e.message); throw e } }));
  await browser.close(); process.exit(out.some(x => x.status === 'rejected') ? 1 : 0);
})();
