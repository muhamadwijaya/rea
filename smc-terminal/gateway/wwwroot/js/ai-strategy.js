// AI TRAINING › STRATEGI AI (desktop and the Android app): SHARX's own strategy behind its 80 % gate, per asset and
// timeframe — AKTIF (passes the gate: traded), DIJEDA (its live trades fell below 80 %: re-tuned first), BELAJAR (not
// proven yet: recorded, not traded) — with the live record of its traded signals and a button that evolves it now
// (/api/training/ai, /api/training/ai/evolve; engine/app/ai_strategy.py and training.py).
import { api, esc } from './util.js';

const pct = (v) => (v == null ? '–' : `${(v * 100).toFixed(1)}%`);
const rr = (v) => (v == null ? '–' : `${v > 0 ? '+' : ''}${Number(v).toFixed(3)}R`);
const TAG = { aktif: 'bull', dijeda: 'bear', belajar: 'ghost' };
const FILTERS = [['aktif', 'AKTIF'], ['dijeda', 'DIJEDA'], ['belajar', 'BELAJAR'], ['all', 'SEMUA']];
const STYLE = `
.ais { display: flex; flex-direction: column; gap: 8px; padding: 8px 10px 14px; font-size: 11.5px; }
.ais-kpis { display: grid; grid-template-columns: repeat(auto-fit, minmax(120px, 1fr)); gap: 6px; }
.ais-kpis div { border: 1px solid var(--line); border-radius: 3px; padding: 6px 8px; }
.ais-kpis span { display: block; font-size: 9.5px; letter-spacing: .12em; color: var(--muted); }
.ais-kpis b { font-size: 18px; }
.ais-bar { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; }
.ais-bar button.f { font: inherit; font-size: 10px; font-weight: 700; letter-spacing: .06em; padding: 4px 9px; border-radius: 3px;
  cursor: pointer; background: transparent; color: var(--text-2); border: 1px solid var(--line-2); }
.ais-bar button.f.active { color: #002644; background: var(--go); border-color: var(--go); }
.ais .co-table td { padding: 3px 4px; border-bottom: 1px solid var(--line); vertical-align: top; }
.ais .co-table td small { display: block; color: var(--muted); font-size: 9.5px; }
.ais .co-table tbody tr[data-sym] { cursor: pointer; }
.ais .co-table tbody tr[data-sym]:hover { background: var(--accent-bg); }
.ais .btn { padding: 2px 7px; font-size: 9.5px; }
.ais-result { border: 1px solid var(--line); border-radius: 3px; padding: 6px 8px; }
`;

function injectStyle() {
  if (document.getElementById('ais-style')) return;
  const s = document.createElement('style');
  s.id = 'ais-style';
  s.textContent = STYLE;
  document.head.appendChild(s);
}

function rows(pairs) {
  return pairs.map((x) => `<tr data-sym="${esc(x.symbol)}" data-tf="${esc(x.tf)}">
    <td><span class="tag ${TAG[x.status] || 'ghost'}">${esc(x.label)}</span></td>
    <td><b>${esc(x.symbol)}</b><small>${esc(x.tf.toUpperCase())} · v${x.version}</small></td>
    <td>${esc(x.setupLabel)}<small>target ${x.tpAtr}×ATR · stop ${x.slAtr}×ATR · ${x.hold} candle</small></td>
    <td class="${(x.test.winRate || 0) >= 0.8 ? 'up' : ''}">${pct(x.test.winRate)}<small>${x.test.trades ?? 0} trade · ${rr(x.test.expectancyR)}</small></td>
    <td>${pct(x.validation.winRate)}<small>${x.validation.trades ?? 0} trade</small></td>
    <td class="${x.live.trades ? ((x.live.winRate || 0) >= 0.8 ? 'up' : 'down') : ''}">${x.live.trades ? pct(x.live.winRate) : '–'}<small>${x.live.trades} trade live</small></td>
    <td><button class="btn" data-evolve="${esc(x.symbol)}" data-etf="${esc(x.tf)}" title="Evolusi setelan pair ini sekarang">EVOLUSI</button></td></tr>`).join('');
}

/** Mounts the STRATEGI AI board into `el`; show() loads it. */
export function mountAiStrategy(el) {
  injectStyle();
  let filter = 'aktif';
  let data = null;
  let busy = false;
  el.innerHTML = '<div class="ais"><div class="empty">Memuat strategi AI…</div></div>';
  const box = () => el.querySelector('.ais');

  const render = (result = '') => {
    const d = data;
    const c = d.counts || {};
    const shown = filter === 'all' ? d.pairs : d.pairs.filter((x) => x.status === filter);
    box().innerHTML = `
      <div class="note" style="margin-top:0">STRATEGI AI ${d.active ? '<b class="up">AKTIF dipakai</b>' : '<b>belum dipilih</b> (pilih di ⚙ PENGATURAN)'} —
        strategi buatan AI SHARX untuk semua aset: pullback searah tren (RSI(2), Bollinger, EMA20, sapuan likuiditas) dengan limit order,
        target kecil yang sering tercapai, stop & batas waktu, setelah biaya. Hanya diperdagangkan bila lolos <b>gerbang ${pct(d.gate.winRate)}</b>
        di data validasi (tempat setelan dipilih, ≥ ${d.gate.validTrades} trade) <b>dan</b> di data uji terakhir yang tidak dipakai memilih
        (≥ ${d.gate.trades} trade, batas bawah ≥ ${pct(d.gate.low)}, ekspektasi positif). Dijeda otomatis bila ${d.gate.liveMin} dari
        ${d.gate.liveWindow} trade live terakhirnya di bawah ${pct(d.gate.winRate)}, lalu dievolusi oleh training dan JARVIS.</div>
      <div class="ais-kpis">
        <div><span>AKTIF (DIPERDAGANGKAN)</span><b class="up">${c.aktif ?? 0}</b></div>
        <div><span>DIJEDA</span><b class="${c.dijeda ? 'down' : ''}">${c.dijeda ?? 0}</b></div>
        <div><span>BELAJAR</span><b>${c.belajar ?? 0}</b></div>
        <div><span>WIN RATE LIVE (DIPERDAGANGKAN)</span><b class="${d.live.trades ? ((d.live.winRate || 0) >= d.gate.winRate ? 'up' : 'down') : ''}">${pct(d.live.winRate)}</b></div>
        <div><span>TRADE LIVE · EKSPEKTASI</span><b>${d.live.trades}</b> <small class="dim">${rr(d.live.expectancyR)}</small></div>
      </div>
      <div class="ais-bar">${FILTERS.map(([k, l]) => `<button class="f ${k === filter ? 'active' : ''}" data-filter="${k}">${l}</button>`).join('')}
        <button class="btn-primary ais-evolve" ${busy ? 'disabled' : ''} title="Evolusi pair yang dijeda, lalu yang paling dekat ke gerbang">${busy ? 'MENGEVOLUSI…' : '✦ EVOLUSI SEKARANG'}</button>
        ${d.tuning ? `<span class="dim">training: ${esc(d.tuning)}</span>` : ''}</div>
      ${result}
      ${shown.length ? `<table class="co-table"><thead><tr><th>Status</th><th>Aset</th><th>Setup</th><th>Data uji</th><th>Validasi</th><th>Live</th><th></th></tr></thead>
        <tbody>${rows(shown.slice(0, 200))}</tbody></table>` : `<div class="empty">${filter === 'aktif'
        ? 'Belum ada aset yang lolos gerbang 80%. Training sedang mengevolusi setelannya; aset yang belum lolos tidak diperdagangkan.'
        : 'Tidak ada aset di daftar ini.'}</div>`}
      <div class="note">${d.evaluated} pasangan aset & timeframe sudah dievaluasi. Hasil masa lalu dan trade virtual, bukan jaminan ke depan dan bukan saran investasi.</div>`;
  };

  const load = async () => {
    try {
      data = await api('/api/training/ai');
      render();
    } catch (e) {
      box().innerHTML = `<div class="error-box">${esc(e.message)}</div>`;
    }
  };

  const evolve = async (symbol = null, tf = null) => {
    if (busy) return;
    busy = true;
    render('<div class="ais-result dim">Mengevolusi strategi AI… (beberapa detik sampai satu menit)</div>');
    try {
      const out = await api('/api/training/ai/evolve', { json: symbol ? { symbol, tf } : {} });
      data = await api('/api/training/ai');
      busy = false;
      render(`<div class="ais-result"><b>HASIL EVOLUSI</b>${(out.results || []).map((r) => `<div>${esc(r.symbol)} ${esc(r.tf.toUpperCase())}: ${esc(r.result)}${r.after
        ? ` · ${esc(r.before?.label || '')} → <b>${esc(r.after.label)}</b> · uji ${pct(r.after.test?.winRate)} (${r.after.test?.trades ?? 0} trade)` : ''}</div>`).join('') || '<div class="dim">tidak ada yang perlu dievolusi</div>'}</div>`);
    } catch (e) {
      busy = false;
      render(`<div class="error-box">${esc(e.message)}</div>`);
    }
  };

  el.addEventListener('click', (e) => {
    const f = e.target.closest('[data-filter]');
    if (f) { filter = f.dataset.filter; render(); return; }
    if (e.target.closest('.ais-evolve')) { evolve(); return; }
    const ev = e.target.closest('[data-evolve]');
    if (ev) { evolve(ev.dataset.evolve, ev.dataset.etf); return; }
    const row = e.target.closest('tr[data-sym]');
    if (row && !e.target.closest('button')) window.SMC?.openAnalysis?.(row.dataset.sym, row.dataset.tf);
  });

  return { show: load };
}
