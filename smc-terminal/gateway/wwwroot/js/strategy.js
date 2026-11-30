// Strategy setting and the new strategy's plan, shared by the desktop and the Android app.
//   ⚙ PENGATURAN (top bar): STRATEGI LAMA (SMC), STRATEGI BARU (institutional: the techniques of
//   github.com/karidasd/forex-institutional-scalper, engine/app/institutional.py) or STRATEGI AI (SHARX's own setups
//   behind an 80 % win-rate gate, engine/app/ai_strategy.py); for news: who reads the analysis in
//   the pop-up (JARVIS on the phone, the app's TTS voice, or no voice) and whether the chart of a news item's asset
//   opens by itself (both settings of the news voice assistant, voice.js).
//   PLAN tab: with the new strategy, its plan for the asset (day-trade setup with every confluence and its points,
//   the scalper's six gates, the market profile, lots for the balance) — /api/institutional.
import { api, esc, fmtPrice } from './util.js';

export const SOURCE_URL = 'https://github.com/karidasd/forex-institutional-scalper';
// Every strategy of that repository (engine/app/institutional.py): what it trades, as written in the script it comes
// from. The AI training tries all of them and keeps the best one per pair on out-of-sample data.
const S = (label, from, arah, entry, sl, target, be, jam, waktu) => ({ label, from, arah, entry, sl, target, be, jam, waktu });
export const INST_STRATEGY = {
  MTF_TREND: S('MTF TREND', 'backtester.py', 'EMA9/21 + ZLEMA20 searah tren H1, bertahan 3 candle, ADX ≥ 18, di sisi EMA200, tidak menabrak pivot R1/S1 kemarin',
    'close candle sinyal', 'swing 8 candle / 1,8 ATR (8–50 pip)', 'TP1 2R (50%), TP2 3,5R (setelan bisa TP1 1,8R)', 'sesuai setelan: +1R, setelah TP1, atau tanpa BE',
    'London 07:00–10:30 & New York 12:30–15:00 UTC, 1 trade/hari', '24 candle'),
  SESSION_TARGET: S('SESSION TARGET', 'backtester.py', 'sweep high/low range Asia (12–45 pip) lalu close kembali masuk range',
    'close candle sinyal', 'di balik wick sweep ∓ 0,4 ATR (8–50 pip)', 'TP1 2R (50%), TP2 3,5R (setelan bisa TP1 1,8R)', 'sesuai setelan: +1R, setelah TP1, atau tanpa BE',
    'London 07:00–10:30 & New York 12:30–15:00 UTC, 1 trade/hari', '24 candle'),
  TREND_FVG: S('TREND FVG', 'test_trend_fvg.py', 'EMA20 > EMA50 > EMA200 (jual: kebalikannya), candle menyentuh EMA20 lalu close kembali di sisi tren',
    'close candle sinyal', 'di balik low/high 3 candle & EMA50 ∓ 0,4 ATR (8–35 pip)', 'TP1 2R (50%), TP2 3,5R', 'SL ke entry + spread di +1R',
    'jam 07–10 & 12–15 UTC, 1 trade/hari', '20 candle'),
  MTF_MOMENTUM: S('MTF MOMENTUM', 'test_mtf_momentum.py', 'konsensus MTF (EMA9/21, ZLEMA20, tren H1) bertahan 3 candle, ADX ≥ 18, tidak menabrak pivot R1/S1',
    'close candle sinyal', 'max(1,5 ATR, 12 pip) (10–45 pip)', 'TP1 1,8R (50%), TP2 3,2R', 'SL ke entry + spread di +1R', '07–16 UTC, 1 trade/hari', '24 candle'),
  H1_FLOW: S('H1 FLOW', 'test_h1_engine.py', 'candle H1: EMA20 > EMA50 > EMA200, pullback ke EMA20, RSI 45–68 (jual: kebalikannya, RSI 32–55)',
    'close candle H1', 'di balik candle sebelumnya & EMA50 ∓ 0,5 ATR (15–55 pip)', 'TP1 2R (50%), TP2 3,5R', 'SL ke entry + spread di +1R', 'jam 07–10 & 12–15 UTC', '48 candle H1'),
  SESSION_RANGE: S('SESSION RANGE', 'test_session_target.py', 'range Asia 12–40 pip disapu lalu close kembali masuk dengan candle searah',
    'close candle sinyal', 'di balik wick sweep ∓ 0,3 ATR (≥ 6 pip)', 'satu target: sisi lain range Asia ∓ 2 pip (≥ 1,5 × SL)', 'SL ke entry + spread saat harga separuh jalan ke target',
    '07:00–09:30 UTC, 1 trade/hari', '28 candle atau 16:00 UTC'),
  ULTIMATE: S('ULTIMATE', 'test_ultimate.py', 'EMA9 > EMA21 > EMA50 > EMA200, candle sebelumnya menyentuh EMA21, close kembali di sisi EMA9',
    'close candle sinyal', 'di balik candle sebelumnya & EMA50 ∓ 0,4 ATR (8–35 pip)', 'satu target 3,5R', 'di +0,8R SL dikunci +0,2R lalu trailing EMA21 ∓ 0,3 ATR',
    '07–15 UTC, 1 trade/hari', '36 candle'),
  OPTIMIZED: S('OPTIMIZED', 'test_loss_fixes.py', 'konsensus MTF bertahan 3 candle, ADX ≥ 18, di sisi EMA200', 'close candle sinyal',
    'swing 8 candle / 1,8 ATR (12–45 pip)', 'TP1 2R (50%), TP2 3,5R', 'SL ke entry + spread di +0,85R', 'London 07:00–10:30 & New York 12:30–14:59 UTC, 1 trade/hari', '28 candle'),
  SNIPER: S('SNIPER', 'optimize_test.py', 'range Asia 10–50 pip disapu & ditolak (wick ≥ 30 %), dekat/di sisi EMA200 atau RSI < 42 / > 58',
    'close candle sinyal', 'di balik sweep ∓ 0,5 ATR (8–40 pip)', 'TP1 1,8R (50%), TP2 3,5R', 'SL ke entry + spread di +1R', '07:00–09:30 & 12:00–14:30 UTC, 1 trade/hari', '28 candle'),
  SCALP_M1: S('SCALPER M1', 'test_3_be_modes.py', 'spread ≤ 16 % ATR M5, ADX M5 ≥ 18, close > EMA9 > EMA21 M5, body ≥ 0,9 × range M1, tren M15 searah, lalu sweep 13 candle / micro-CHoCH',
    'close candle M1', '3–6 pip', 'TP1 1,8R (50%), TP2 3R', 'SL ke entry + spread setelah TP1', 'semua jam, jeda 5 menit antar scalp', '20 candle M1'),
};
/** One line: what a repository strategy trades. */
export const instRuleText = (x) => `${x.arah}; entry ${x.entry}; SL ${x.sl}; ${x.target}; break-even: ${x.be}; ${x.jam}; tutup ${x.waktu}`;
let state = null;  // GET /api/strategy: { strategy, choices, institutional: { symbols, tf, source } }
let loading = null;

/** The stored choice (asked once, then kept in sync by setStrategy). */
export function loadStrategy(force = false) {
  if (state && !force) return Promise.resolve(state);
  loading ??= api('/api/strategy').then((s) => { state = s; return s; }).finally(() => { loading = null; });
  return loading;
}

export const strategyNow = () => state?.strategy || 'smc';
export const covers = (symbol) => !!state?.institutional?.symbols?.includes(String(symbol || '').toUpperCase());
/** The new strategy applies to this asset (it trains on 15M; its PLAN reads M1 … D1 itself). */
export const usesInstitutional = (symbol) => strategyNow() === 'institutional' && covers(symbol);

export async function setStrategy(key) {
  state = await api('/api/strategy', { json: { strategy: key } });
  window.dispatchEvent(new CustomEvent('sharx:strategy', { detail: state }));
  return state;
}

const STYLE = `
.st-wrap { position: relative; }
.st-toggle { background: var(--panel); border: 1px solid var(--line-2); color: var(--muted); height: 30px; border-radius: 3px;
  cursor: pointer; font-size: 11px; font-weight: 700; letter-spacing: .06em; padding: 0 9px; white-space: nowrap; }
.st-toggle.new { border-color: var(--accent); color: var(--accent-2); }
.st-pop { position: absolute; right: 0; top: 38px; z-index: 61; width: 380px; max-width: calc(100vw - 16px); background: var(--panel-2);
  border: 1px solid var(--line-2); border-radius: 4px; padding: 10px 12px; box-shadow: var(--shadow); display: flex;
  flex-direction: column; gap: 7px; font-size: 11.5px; }
.st-pop h5 { margin: 4px 0 0; font-size: 9.5px; letter-spacing: .14em; color: var(--muted); }
.st-choice { display: flex; gap: 8px; align-items: flex-start; border: 1px solid var(--line-2); border-radius: 3px; padding: 7px 9px; cursor: pointer; }
.st-choice.on { border-color: var(--accent); background: var(--accent-bg); }
.st-choice input { margin-top: 2px; }
.st-choice b { display: block; font-size: 11px; letter-spacing: .06em; }
.st-choice small { display: block; color: var(--muted); font-size: 10.5px; line-height: 1.45; margin-top: 2px; }
.st-field { display: flex; flex-direction: column; gap: 4px; color: var(--muted); font-size: 10.5px; }
.st-field select { width: 100%; }
.in-plan h5 { margin: 10px 0 5px; font-size: 9.5px; letter-spacing: .14em; color: var(--muted); }
.in-head { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; }
.in-reasons { list-style: none; margin: 6px 0 0; padding: 0; display: grid; gap: 3px; }
.in-reasons li { display: flex; gap: 6px; font-size: 11px; }
.in-reasons li b { min-width: 30px; text-align: right; color: var(--accent-2); }
.in-gates { display: grid; gap: 3px; font-size: 11px; }
.in-gates div { display: grid; grid-template-columns: 16px 150px 1fr; gap: 6px; }
.in-csm { display: grid; grid-template-columns: 34px 1fr 42px; gap: 3px 6px; align-items: center; font-size: 10.5px; }
.in-csm i { display: block; height: 6px; border-radius: 2px; }
.in-sides { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
.in-sides > div { background: var(--bg-2); border: 1px solid var(--line); padding: 6px 8px; border-radius: 3px; }
@media (max-width: 700px) { .in-sides { grid-template-columns: 1fr; } .in-gates div { grid-template-columns: 16px 110px 1fr; } }
`;

function injectStyle() {
  if (document.getElementById('st-style')) return;
  const s = document.createElement('style');
  s.id = 'st-style';
  s.textContent = STYLE;
  document.head.appendChild(s);
}

const CHOICE_TEXT = {
  smc: 'Aturan SMC SHARX: setiap BOS / CHoCH → entry di area FVG, SL ATR band, TP1 puncak break, TP2 lanjutan. Semua aset & timeframe.',
  ai: 'Strategi buatan AI SHARX untuk semua aset & timeframe: pullback searah tren (RSI(2), Bollinger, EMA20, sapuan likuiditas) dengan limit order, target kecil yang sering tercapai, stop & batas waktu, dihitung setelah biaya. Hanya diperdagangkan di aset yang lolos gerbang win rate 80% di data yang tidak dipakai memilih setelannya; dijeda otomatis bila trade live-nya turun di bawah 80%, lalu dievolusi oleh training dan JARVIS. Bukan jaminan hasil.',
  institutional: 'Teknik repo forex-institutional-scalper: arus dana 8 mata uang, ADR, sesi & killzone, D1/H4/H1, sweep likuiditas, VWAP, CHoCH, FVG, divergensi RSI, scalper 6 gerbang; training AI memakai semua 9 strategi backtest repo (MTF TREND, SESSION TARGET, TREND FVG, MTF MOMENTUM, H1 FLOW, SESSION RANGE, ULTIMATE, OPTIMIZED, SNIPER) dan memilih yang terbaik per pair. Hanya 28 pair forex + emas & perak (training di 15M); aset lain tetap SMC.',
};

/** The ⚙ PENGATURAN button and its panel in the top bar. */
export function mountSettings() {
  const right = document.querySelector('.top-right');
  if (!right || document.getElementById('st-toggle')) return;
  injectStyle();
  right.insertAdjacentHTML('afterbegin', `<div class="st-wrap"><button class="st-toggle" id="st-toggle" title="Pengaturan: strategi trading & tampilan berita">⚙ PENGATURAN</button>
    <div class="st-pop hidden" id="st-pop"></div></div>`);
  const btn = document.getElementById('st-toggle');
  const pop = document.getElementById('st-pop');
  const voice = () => window.SMC?.voice;
  const render = () => {
    const now = strategyNow();
    const auto = voice()?.settings?.autoChart !== false;
    const reader = voice()?.readerChoices?.();
    pop.innerHTML = `<h5>STRATEGI TRADING</h5>
      ${(state?.choices || [{ key: 'smc', label: 'STRATEGI LAMA · SMC' }, { key: 'institutional', label: 'STRATEGI BARU · INSTITUSIONAL' },
    { key: 'ai', label: 'STRATEGI AI · JARVIS' }]).map((c) => `
        <label class="st-choice ${c.key === now ? 'on' : ''}"><input type="radio" name="st-strategy" value="${esc(c.key)}" ${c.key === now ? 'checked' : ''}>
          <span><b>${esc(c.label)}</b><small>${esc(CHOICE_TEXT[c.key] || '')}</small></span></label>`).join('')}
      <div class="note">Dipakai di tab PLAN, training AI (virtual trading, Lab, chart training) dan JARVIS. Hasil belajar tiap strategi disimpan terpisah: berpindah tidak menghapus apa pun.
        Sumber strategi baru: <a href="${SOURCE_URL}" target="_blank" rel="noopener">karidasd/forex-institutional-scalper</a> (lisensi MIT menurut README-nya).</div>
      <h5>BERITA</h5>
      ${reader ? `<label class="st-field">Pembaca analisa berita di pop-up
        <select class="input" data-st="reader">${reader.choices.map(([k, l]) => `<option value="${esc(k)}" ${k === reader.value ? 'selected' : ''}>${esc(l)}</option>`).join('')}</select></label>
        ${reader.note ? `<div class="note">${esc(reader.note)}</div>` : ''}` : ''}
      <label class="check"><input type="checkbox" data-st="autoChart" ${auto ? 'checked' : ''} ${voice()?.setOption ? '' : 'disabled'}>
        Tampilkan chart aset otomatis saat berita dianalisa</label>
      <div class="note st-msg"></div>`;
  };
  btn.addEventListener('click', async (e) => {
    e.stopPropagation();
    pop.classList.toggle('hidden');
    if (pop.classList.contains('hidden')) return;
    render();
    try { await loadStrategy(true); render(); } catch (err) { pop.querySelector('.st-msg').textContent = `Strategi belum terbaca: ${err.message}`; }
  });
  document.addEventListener('click', (e) => { if (!e.target.closest('.st-wrap')) pop.classList.add('hidden'); });
  pop.addEventListener('change', async (e) => {
    if (e.target.name === 'st-strategy') {
      try {
        await setStrategy(e.target.value);
        render();
        pop.querySelector('.st-msg').textContent = {
          institutional: 'Strategi baru aktif untuk 28 pair forex, emas & perak. Training AI mulai mengisi catatannya sendiri.',
          ai: 'Strategi AI aktif untuk semua aset. Training mulai mengevolusi setelannya; hanya aset yang lolos gerbang 80% yang diperdagangkan (AI TRAINING › STRATEGI AI).',
        }[e.target.value] || 'Strategi lama (SMC) aktif untuk semua aset.';
      } catch (err) { render(); pop.querySelector('.st-msg').textContent = `Gagal menyimpan: ${err.message}`; }
    } else if (e.target.dataset.st === 'autoChart') {
      voice()?.setOption?.('autoChart', e.target.checked);
    } else if (e.target.dataset.st === 'reader') {
      voice()?.setOption?.('reader', e.target.value);
      render();  // its note says what the chosen reader does now
    }
  });
  const mark = () => {
    btn.classList.toggle('new', strategyNow() !== 'smc');
    btn.textContent = { institutional: '⚙ STRATEGI BARU', ai: '⚙ STRATEGI AI' }[strategyNow()] || '⚙ PENGATURAN';
  };
  window.addEventListener('sharx:strategy', mark);
  loadStrategy().then(mark).catch(() => { /* engine warming up: asked again when the panel opens */ });
}

// ------------------------------------------------------------------ the new strategy's plan (PLAN tab)

const SIDE = { BUY: ['BUY', 'bull'], SELL: ['SELL', 'bear'] };
const pct = (v) => (v == null ? '–' : `${Number(v).toFixed(1)}%`);
const signed = (v) => (v == null ? '–' : `${v > 0 ? '+' : ''}${Number(v).toFixed(1)}`);
const TREND = { BULLISH: ['▲ naik', 'up'], BEARISH: ['▼ turun', 'down'], CHOP: ['↔ sideways', 'flat'], NEUTRAL: ['–', 'dim'] };
const trend = (t) => { const [w, c] = TREND[t] || [t || '–', 'dim']; return `<b class="${c}">${esc(w)}</b>`; };

function reasonsHtml(list, side = null) {
  const pen = side?.penalties || [];
  if (!list?.length && !pen.length) return '<div class="note">Belum ada konfluensi.</div>';
  return `<ul class="in-reasons">${(list || []).map((r) => `<li><b>+${esc(r.points)}</b><span>${esc(r.text)}</span></li>`).join('')}
    ${pen.map((r) => `<li><b class="down">${esc(r.points)}</b><span>${esc(r.text)}</span></li>`).join('')}
    ${side?.killzone ? `<li><b>×${String(side.killzone).replace('.', ',')}</b><span>killzone (skor dikali, maks 100)</span></li>` : ''}</ul>`;
}

function setupHtml(s, fmt, kind) {
  const [word, cls] = SIDE[s.direction] || [s.direction, 'neu'];
  const be = kind === 'scalp' ? `${fmt(s.be)} <span class="dim">(+${esc(s.be_pips)} pip = 0,9R)</span>` : 'stop ke entry di +1R';
  return `<div class="in-head"><span class="tag ${cls}">${word} · ${kind === 'scalp' ? 'SCALP M1/M5' : 'DAY TRADE'}</span>
      <b>${esc(s.name)}</b><span class="tag info">SKOR ${esc(s.score)} · ${esc(s.grade)}</span>${s.session ? `<span class="muted">${esc(s.session)}</span>` : ''}</div>
    <div class="plan-grid">
      <div><div class="k">ENTRY (${esc(s.order || 'MARKET')})</div><div class="v accent">${fmt(s.entry)}</div></div>
      <div><div class="k">STOP LOSS</div><div class="v down">${fmt(s.stop)} <span class="dim">(${esc(s.sl_pips)} pip)</span></div></div>
      <div><div class="k">TP1 · 50% DITUTUP</div><div class="v up">${fmt(s.tp1)} <span class="dim">(${esc(s.tp1_pips)} pip)</span></div></div>
      <div><div class="k">TP2</div><div class="v up">${fmt(s.tp2)} <span class="dim">(${esc(s.tp2_pips)} pip)</span></div></div>
      <div><div class="k">RISK : REWARD</div><div class="v">${(s.rr || []).map((r) => `1:${r}`).join(' · ')}</div></div>
      <div><div class="k">BREAK-EVEN</div><div class="v">${be}</div></div>
    </div>
    ${s.invalidation ? `<div class="note">${esc(s.invalidation)}</div>` : ''}${s.duration ? `<div class="note">Durasi khas: ${esc(s.duration)}</div>` : ''}
    <h5>ALASAN (POIN KONFLUENSI)</h5>${Array.isArray(s.reasons) && typeof s.reasons[0] === 'string'
      ? `<ul class="in-reasons">${s.reasons.map((r) => `<li><b>✔</b><span>${esc(r)}</span></li>`).join('')}</ul>` : reasonsHtml(s.reasons)}`;
}

/** The plan of /api/institutional as HTML (decimals: the asset's price decimals). */
export function institutionalHtml(p, decimals) {
  if (!p) return '';
  const fmt = (v) => fmtPrice(v, decimals);
  if (!p.supported) return `<div class="note">${esc(p.why || 'Strategi baru tidak tersedia untuk aset ini.')} Aset ini memakai strategi lama (SMC).</div>`;
  const d = p.daytrade || {}, sc = p.scalp || {}, pr = p.profile || {}, ses = p.session || {};
  const adr = pr.adr || {}, htf = pr.htf || {}, div = pr.divergence || {};
  const csm = Object.entries(pr.csm || {});
  const top = Math.max(1, ...csm.map(([, v]) => Math.abs(v)));
  const sz = p.sizing;
  const when = p.asOf ? new Date(p.asOf * 1000).toLocaleTimeString('id-ID', { hour: '2-digit', minute: '2-digit' }) : '';
  return `<div class="in-plan">
    <div class="in-head"><span class="tag info">STRATEGI BARU · INSTITUSIONAL</span><span class="muted">${esc(ses.utc || '')}${when ? ` · dihitung ${when}` : ''}</span>
      <span class="muted">${esc((ses.active || []).join(' · '))}${ses.is_killzone ? ' · <b class="up">KILLZONE ×1,15</b>' : ''}</span></div>
    <h5>SETUP DAY TRADE (M15 / M5)</h5>
    ${d.setup ? setupHtml(d.setup, fmt, 'day') : `<div class="note">Belum ada setup: ${esc(d.why || '–')}.</div>`}
    <div class="in-sides">
      <div><b class="up">BUY ${esc(d.buy?.score ?? 0)}</b> / 100${reasonsHtml(d.buy?.reasons, d.buy)}</div>
      <div><b class="down">SELL ${esc(d.sell?.score ?? 0)}</b> / 100${reasonsHtml(d.sell?.reasons, d.sell)}</div>
    </div>
    <div class="note">Setup bila skor ≥ ${esc(p.rules?.minScore ?? 55)} (A+ ≥ 85, A ≥ 70, B ≥ 55) dan ADR terpakai ≤ ${esc(p.rules?.adrBlock ?? 75)}%.
      SL di balik wick sweep / swing ± 0,3 ATR (6–40 pip, emas 50–150), TP1 2R (50% ditutup), TP2 3,5R.</div>
    <h5>SCALPER · 6 GERBANG (M1 / M5)</h5>
    <div class="in-gates">${(sc.gates || []).map((g) => `<div><b class="${g.ok ? 'up' : 'down'}">${g.ok ? '✔' : '✘'}</b><span>${esc(g.gate)}</span><span class="muted">${esc(g.detail)}</span></div>`).join('')
      || '<div class="muted">–</div>'}</div>
    ${sc.setup ? setupHtml(sc.setup, fmt, 'scalp') : `<div class="note">Belum ada scalp: ${esc(sc.why || '–')}.</div>`}
    <h5>PROFIL PASAR</h5>
    <div class="plan-grid">
      <div><div class="k">ADR 14 HARI</div><div class="v">${esc(adr.adr_pips ?? '–')} pip · hari ini ${pct(adr.pct_consumed)}</div><div class="k">${esc(adr.status || '')} · sisa ${esc(adr.remaining_pips ?? '–')} pip</div></div>
      <div><div class="k">TREN D1 · H4 · H1</div><div class="v">${trend(htf.d1)} · ${trend(htf.h4)} · ${trend(htf.h1)}</div><div class="k">${esc(htf.bias || '')} (${esc(htf.aligned ?? 0)}/3 searah)</div></div>
      <div><div class="k">ARUS DANA ${esc(div.base || '')} vs ${esc(div.quote || '')}</div><div class="v">${signed(div.net)}</div><div class="k">${esc(div.bias || '')}</div></div>
      <div><div class="k">ATR M15</div><div class="v">${esc(pr.atr_pips ?? '–')} pip</div></div>
    </div>
    <div class="in-csm" style="margin-top:8px">${csm.map(([c, v]) => `<b>${esc(c)}</b><span><i style="width:${Math.round((Math.abs(v) / top) * 100)}%;background:${v >= 0 ? 'var(--bull)' : 'var(--bear)'}"></i></span><span class="${v >= 0 ? 'up' : 'down'}">${signed(v)}</span>`).join('')}</div>
    <h5>KONFLUENSI</h5>
    <div class="in-gates">
      <div><b>•</b><span>Liquidity sweep</span><span class="muted">${esc(d.sweep?.text || 'tidak ada')}</span></div>
      <div><b>•</b><span>VWAP sesi (M5)</span><span class="muted">${d.vwap?.vwap != null ? `${fmt(d.vwap.vwap)} · z ${esc(d.vwap.z)} · ${esc(d.vwap.zone || '')}` : '–'}</span></div>
      <div><b>•</b><span>CHoCH M5</span><span class="muted">${esc(d.choch?.type || 'NONE')}${d.choch?.level != null ? ` @ ${fmt(d.choch.level)}` : ''}</span></div>
      <div><b>•</b><span>FVG M5</span><span class="muted">${esc(d.fvg?.type || 'NONE')}${d.fvg?.bottom != null ? ` ${fmt(d.fvg.bottom)}–${fmt(d.fvg.top)}` : ''}</span></div>
      <div><b>•</b><span>Divergensi RSI M15</span><span class="muted">${esc(d.rsi?.divergence || 'NONE')}</span></div>
    </div>
    ${sz?.lots != null ? `<h5>UKURAN POSISI</h5><div class="note">Saldo ${esc(sz.balance)} ${esc(sz.account || '')}, risiko ${esc(sz.riskPct)}%: <b>${esc(sz.lots)} lot</b>
      (nilai 1 pip/lot ${esc(sz.pip_value)} ${esc(sz.account || '')}, risiko nyata ${esc(sz.risk)} ${esc(sz.account || '')}).</div>` : sz?.note ? `<div class="note">${esc(sz.note)}</div>` : ''}
    ${(p.notes || []).map((n) => `<div class="note">⚠ ${esc(n)}</div>`).join('')}
    <div class="note">Sumber: <a href="${SOURCE_URL}" target="_blank" rel="noopener">karidasd/forex-institutional-scalper</a>, dihitung ulang di SHARX dengan data Yahoo Finance.
      Hasil aturan otomatis — bukan saran investasi.</div>
  </div>`;
}

/** Price levels of the plan for the chart (entry, stop, TP1, TP2), or null when there is no setup. */
export function planLevels(p) {
  const s = p?.daytrade?.setup || p?.scalp?.setup;
  return s ? { entry: s.entry, stop: s.stop, targets: [s.tp1, s.tp2] } : null;
}

/** Mounts the plan into `el`; load(symbol, decimals, balance) fetches and renders it, onPlan(plan) follows. */
export function mountInstitutionalPlan(el, { onPlan } = {}) {
  injectStyle();
  let seq = 0;
  let last = { key: '', at: 0, plan: null };
  const render = (plan, decimals) => { el.innerHTML = institutionalHtml(plan, decimals); };
  return {
    async load(symbol, decimals, { balance = 10000, risk = 1, maxAgeMs = 30000 } = {}) {
      const key = `${symbol}|${balance}|${risk}`;
      if (last.key === key && Date.now() - last.at < maxAgeMs && last.plan) { render(last.plan, decimals); onPlan?.(last.plan); return last.plan; }
      const my = ++seq;
      if (!el.querySelector('.in-plan')) el.innerHTML = '<div class="loading">Strategi baru membaca M1 … D1 dan arus dana 28 pair</div>';
      try {
        const plan = await api(`/api/institutional?symbol=${encodeURIComponent(symbol)}&balance=${encodeURIComponent(balance)}&risk=${encodeURIComponent(risk)}`);
        if (my !== seq) return null;
        last = { key, at: Date.now(), plan };
        render(plan, decimals);
        onPlan?.(plan);
        return plan;
      } catch (err) {
        if (my === seq) el.innerHTML = `<div class="error-box">Strategi baru gagal dihitung: ${esc(err.message)}</div>`;
        return null;
      }
    },
    clear() { seq++; el.innerHTML = ''; },
  };
}
