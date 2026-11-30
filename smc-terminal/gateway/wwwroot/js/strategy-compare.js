// AI TRAINING › PERBANDINGAN STRATEGI, shared by the desktop and the Android app: STRATEGI LAMA (SMC) beside
// STRATEGI BARU (institutional, karidasd/forex-institutional-scalper) on the same closed 15M candles of one pair
// (/api/training/compare). Two charts that scroll and zoom together, each with its own virtual trades; the statistics
// side by side; what the difference does to the chart, measured on these candles; the rules of each; where both held
// a position at the same time; and one journal of both (a row puts both charts on that trade).
import { api, esc, fmtPrice } from './util.js';
import { SmcChart } from './smc-chart.js';
import { INST_STRATEGY } from './strategy.js';

const PREF = 'sharx.compare';
const STRUCTURE = { swing: true, internal: true, pivots: false, ob: false, fvg: false, eq: false, liquidity: false, zones: false, ema: false, plan: false };
const NOTHING = Object.fromEntries(Object.keys(STRUCTURE).map((k) => [k, false]));
const FALLBACK = ['EURUSD', 'GBPUSD', 'USDJPY', 'AUDUSD', 'USDCAD', 'USDCHF', 'NZDUSD', 'XAUUSD', 'XAGUSD', 'GBPJPY', 'EURJPY'];
const STATUS = { win: 'PROFIT', loss: 'LOSS', be: 'BREAK-EVEN', timeout: 'DITUTUP WAKTU', cancelled: 'BATAL', open: 'TERBUKA', pending: 'MENUNGGU' };
const BE_TEXT = { '1r': 'SL pindah ke entry + spread saat harga sudah +1R', tp1: 'SL pindah ke entry + spread setelah TP1', none: 'SL tetap sampai keluar' };
const NAME = { smc: 'LAMA · SMC', institutional: 'BARU · INSTITUSIONAL' };

const pct = (v) => (v == null ? '–' : `${(v * 100).toFixed(1)}%`);
const rr = (v) => (v == null ? '–' : `${v > 0 ? '+' : ''}${Number(v).toFixed(2)}R`);
const num = (v, d = 1) => (v == null ? '–' : Number(v).toLocaleString('id-ID', { maximumFractionDigits: d, minimumFractionDigits: 0 }));
const when = (t) => (t ? new Date(t * 1000).toLocaleString('id-ID', { day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit' }) : '–');
const day = (t) => new Date(t * 1000).toLocaleDateString('id-ID', { day: 'numeric', month: 'short', year: 'numeric' });
const side = (d) => (d > 0 ? '<span class="tag bull">BUY</span>' : '<span class="tag bear">SELL</span>');
const better = (a, b, higher = true) => (a == null || b == null || a === b ? ['', ''] : (higher ? a > b : a < b) ? ['up', ''] : ['', 'up']);
const prefs = () => { try { return JSON.parse(localStorage.getItem(PREF)) || {}; } catch { return {}; } };
const savePrefs = (p) => { try { localStorage.setItem(PREF, JSON.stringify(p)); } catch { /* per-viewer convenience only */ } };

const STYLE = `
.cmp { display: flex; flex-direction: column; gap: 8px; padding: 8px 10px 14px; }
.cmp-bar { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; font-size: 10.5px; }
.cmp-bar select { width: auto; max-width: 200px; }
.cmp-bar button { font: inherit; font-size: 10px; font-weight: 700; letter-spacing: .06em; padding: 4px 9px; border-radius: 3px; cursor: pointer;
  background: transparent; color: var(--text-2); border: 1px solid var(--line-2); }
.cmp-bar button.active { color: #002644; background: var(--go); border-color: var(--go); }
.cmp-pane { border: 1px solid var(--line); border-radius: 3px; display: flex; flex-direction: column; }
.cmp-pane.new { border-color: var(--accent); }
.cmp-title { display: flex; flex-wrap: wrap; gap: 8px; align-items: baseline; padding: 5px 8px; font-size: 10.5px; border-bottom: 1px solid var(--line); }
.cmp-title b { letter-spacing: .08em; }
.cmp-chart { height: 36vh; min-height: 210px; max-height: 420px; flex: none; }
.cmp h5 { margin: 8px 0 3px; font-size: 9.5px; letter-spacing: .14em; color: var(--muted); }
.cmp-sum { font-size: 11.5px; line-height: 1.55; }
.cmp table td.up, .cmp table td .up { color: var(--bull); font-weight: 700; }
.cmp .co-table td { padding: 3px 4px; border-bottom: 1px solid var(--line); text-align: right; vertical-align: top; }
.cmp .co-table td small { display: block; color: var(--muted); font-size: 9.5px; }
.cmp-impact { margin: 0; padding-left: 16px; display: grid; gap: 4px; font-size: 11px; line-height: 1.5; }
.cmp-rules td, .cmp-rules th { text-align: left !important; }
.cmp-journal tbody tr { cursor: pointer; }
.cmp-journal tbody tr:hover { background: var(--accent-bg); }
.cmp-journal tr.new td:nth-child(2) { color: var(--accent-2); }
.cmp-strats tr.sel td { background: var(--accent-bg); }
.cmp-strats td:first-child { text-align: left; }
.cmp-strats .btn { padding: 2px 7px; font-size: 9.5px; }
.cmp table td.down { color: var(--bear); font-weight: 700; }
.cmp-legend { display: flex; flex-wrap: wrap; gap: 10px; color: var(--muted); font-size: 10px; }
`;

function injectStyle() {
  if (document.getElementById('cmp-style')) return;
  const s = document.createElement('style');
  s.id = 'cmp-style';
  s.textContent = STYLE;
  document.head.appendChild(s);
}

/** The SmcChart input of one side: the shared candles (copied: a chart keeps its own), only the old side's BOS/CHoCH. */
function chartData(d, breaks) {
  return { instrument: d.instrument, tf: d.tf, candles: d.candles.map((c) => ({ ...c })), ema: { ema50: [], ema200: [] }, plan: null,
    smc: { breaks, pivots: [], orderBlocks: [], fvgs: [], equalLevels: [], liquidity: { above: [], below: [] } } };
}

function summaryHtml(d) {
  const a = d.smc.stats, b = d.institutional.stats;
  const line = (m) => (m.trades ? `${m.trades} trade selesai, win ${pct(m.winRate)}, ${rr(m.expectancyR)} per trade, total ${rr(m.totalR)}` : 'belum ada trade selesai');
  const verdict = (() => {
    const ea = a.all.expectancyR, eb = b.all.expectancyR;
    if (!a.all.trades || !b.all.trades) return 'Belum bisa dibandingkan: salah satu strategi tidak punya trade selesai di data ini.';
    const winner = ea > eb ? 'strategi lama' : eb > ea ? 'strategi baru' : null;
    const oa = a.outOfSample.expectancyR, ob = b.outOfSample.expectancyR;
    const oos = oa != null && ob != null ? (oa > ob ? 'strategi lama' : ob > oa ? 'strategi baru' : null) : null;
    return `${winner ? `Di data ini ekspektasi per trade lebih baik di <b>${winner}</b>` : 'Ekspektasi per trade sama'}${oos
      ? `; di data uji (30% terakhir, tidak dipakai melatih) <b>${oos}</b> lebih baik` : ''}. Ini hasil satu periode dan satu aset, bukan jaminan ke depan.`;
  })();
  return `<div class="cmp-sum">${esc(d.symbol)} 15M, ${num(d.bars, 0)} candle tertutup yang sama (${day(d.from)} – ${day(d.to)}).
    <b>Lama:</b> ${line(a.all)}. <b class="accent">Baru:</b> ${line(b.all)}. ${verdict}</div>`;
}

function statsHtml(d) {
  const a = d.smc.stats, b = d.institutional.stats, la = d.smc.liveStats, lb = d.institutional.liveStats;
  const row = (label, va, vb, [ca, cb] = ['', ''], note = '') => `<tr><td>${label}${note ? `<small>${note}</small>` : ''}</td><td class="${ca}">${va}</td><td class="${cb}">${vb}</td></tr>`;
  return `<table class="co-table"><thead><tr><th>Simulasi di candle yang sama</th><th>${NAME.smc}</th><th>${NAME.institutional}</th></tr></thead><tbody>
    ${row('Setup terdeteksi', a.signals, b.signals)}
    ${row('Trade terisi', `${a.filled} <small>${pct(a.fillRate)} dari setup</small>`, `${b.filled} <small>${pct(b.fillRate)} dari setup</small>`, ['', ''], 'setup lama bisa batal sebelum harga kembali ke zona')}
    ${row('Trade per minggu', num(a.perWeek, 2), num(b.perWeek, 2))}
    ${row('Selesai: win / loss / BE', `${a.all.trades}: ${a.all.wins} / ${a.all.losses} / ${a.all.breakevens}`, `${b.all.trades}: ${b.all.wins} / ${b.all.losses} / ${b.all.breakevens}`)}
    ${row('Win rate', `${pct(a.all.winRate)} <small>batas bawah ${pct(a.all.winRateLow)}</small>`, `${pct(b.all.winRate)} <small>batas bawah ${pct(b.all.winRateLow)}</small>`, better(a.all.winRate, b.all.winRate))}
    ${row('Ekspektasi per trade', rr(a.all.expectancyR), rr(b.all.expectancyR), better(a.all.expectancyR, b.all.expectancyR))}
    ${row('Total R', rr(a.all.totalR), rr(b.all.totalR), better(a.all.totalR, b.all.totalR))}
    ${row('Profit factor', num(a.all.profitFactor, 2), num(b.all.profitFactor, 2), better(a.all.profitFactor, b.all.profitFactor))}
    ${row('Drawdown terbesar', rr(-a.all.maxDrawdownR), rr(-b.all.maxDrawdownR), better(a.all.maxDrawdownR, b.all.maxDrawdownR, false))}
    ${row('Data uji (30% terakhir)', `${pct(a.outOfSample.winRate)} · ${rr(a.outOfSample.expectancyR)} <small>${a.outOfSample.trades} trade</small>`,
    `${pct(b.outOfSample.winRate)} · ${rr(b.outOfSample.expectancyR)} <small>${b.outOfSample.trades} trade</small>`, better(a.outOfSample.expectancyR, b.outOfSample.expectancyR))}
    ${row('BUY', `${pct(a.buy.winRate)} <small>${a.buy.trades} trade</small>`, `${pct(b.buy.winRate)} <small>${b.buy.trades} trade</small>`)}
    ${row('SELL', `${pct(a.sell.winRate)} <small>${a.sell.trades} trade</small>`, `${pct(b.sell.winRate)} <small>${b.sell.trades} trade</small>`)}
    ${row('Jarak SL rata-rata', `${num(a.slPips)} pip <small>${num(a.slAtr, 2)}× ATR</small>`, `${num(b.slPips)} pip <small>${num(b.slAtr, 2)}× ATR</small>`, ['', ''], `ATR 14 candle 15M ≈ ${num(a.atr ?? b.atr)} pip`)}
    ${row('Target rata-rata TP1 / TP2', `${num(a.rrTp1, 2)}R / ${num(a.rrTarget, 2)}R`, `${num(b.rrTp1, 2)}R / ${num(b.rrTarget, 2)}R`)}
    ${row('TP1 tercapai', pct(a.tp1Share), pct(b.tp1Share))}
    ${row('Menunggu entry', `${num(a.waitBars)} candle`, `${num(b.waitBars)} candle`)}
    ${row('Lama posisi rata-rata', `${num(a.holdHours)} jam`, `${num(b.holdHours)} jam`)}
    ${row('Entry di killzone London / NY', pct(a.killzoneShare), pct(b.killzoneShare))}
    ${row('Jurnal live (trade virtual tercatat)', `${pct(la.winRate)} <small>${la.trades} selesai · ${la.open} terbuka · ${la.pending} menunggu</small>`,
    `${pct(lb.winRate)} <small>${lb.trades} selesai · ${lb.open} terbuka</small>`)}
    ${row('Setelan dipakai', `${d.smc.source} v${d.smc.version}`, d.institutional.source === 'pilihan'
    ? `${esc(INST_STRATEGY[d.institutional.params.strategy]?.label || d.institutional.params.strategy)} <small>dipilih untuk dilihat, setelan bawaan repo</small>`
    : `${d.institutional.source} v${d.institutional.version} · ${esc(INST_STRATEGY[d.institutional.params.strategy]?.label || d.institutional.params.strategy || '')}`)}
  </tbody></table>`;
}

/** The shown repository strategy's rules; the backtester's two follow their tuned setting (TP1, break-even, hours). */
function newRules(pb) {
  const x = INST_STRATEGY[pb.strategy] || INST_STRATEGY.MTF_TREND;
  if (pb.strategy !== 'MTF_TREND' && pb.strategy !== 'SESSION_TARGET') return x;
  return { ...x, target: `TP1 ${num(pb.min_rr, 2)}R (50%), TP2 ${num(pb.min_rr * 1.75, 2)}R`, be: BE_TEXT[pb.breakeven] || pb.breakeven,
    jam: pb.killzone ? 'London 07:00–10:30 & New York 12:30–15:00 UTC, 1 trade/hari' : 'semua jam, 1 trade/hari', waktu: `${pb.hold || 24} candle` };
}

/** What the difference does to the chart, with the numbers measured on these candles. */
function impactHtml(d) {
  const a = d.smc.stats, b = d.institutional.stats, pa = d.smc.params, pb = d.institutional.params;
  const x = newRules(pb);
  const items = [
    `<b>Jumlah kotak trade:</b> chart lama ${a.filled} posisi dari ${a.signals} setup (${a.statuses.cancelled} setup batal tampil sebagai area saja), chart baru ${b.filled} posisi${b.filled < a.filled ? ` — lebih sepi karena syarat entry ${esc(x.label)} lebih ketat` : ''}.`,
    `<b>Garis struktur:</b> chart lama menggambar ${d.smc.breaks.length} BOS/CHoCH (swing & internal); setiap patahan jadi dasar setup. Chart baru (${esc(x.label)}) tidak menggambar BOS/CHoCH karena arah trade-nya dari: ${esc(x.arah)}.`,
    `<b>Garis entry:</b> lama memasang BUY/SELL LIMIT di area FVG (tanpa FVG: order block) dan menunggu harga kembali rata-rata ${num(a.waitBars)} candle (${pct(a.fillRate)} setup terisi); baru masuk langsung di ${esc(x.entry)}, jadi kotaknya mulai tepat di candle itu.`,
    `<b>Kotak merah (SL):</b> lama rata-rata ${num(a.slPips)} pip (${num(a.slAtr, 2)}× ATR, dari ATR band ${num(pa.sl_atr, 2)}×), baru ${num(b.slPips)} pip (${num(b.slAtr, 2)}× ATR; aturannya ${esc(x.sl)})${a.slPips != null && b.slPips != null ? ` — kotak merah ${b.slPips > a.slPips ? 'baru lebih lebar' : 'lama lebih lebar'}` : ''}.`,
    `<b>Kotak hijau (target):</b> lama TP1 di puncak/lembah leg BOS/CHoCH (rata-rata ${num(a.rrTp1, 2)}R) lalu TP2 +${num(pa.ext, 3)}× leg (${num(a.rrTarget, 2)}R); baru ${esc(x.target)} (rata-rata ${num(b.rrTarget, 2)}R).`,
    `<b>Panjang kotak:</b> lama rata-rata ${num(a.holdHours)} jam${pa.hold > 0 ? ` (ditutup paksa setelah ${pa.hold} candle)` : ' tanpa batas waktu'}; baru rata-rata ${num(b.holdHours)} jam, ditutup paksa setelah ${esc(x.waktu)} (label WAKTU).`,
    `<b>Break-even:</b> lama memindah SL ke entry setelah TP1; baru: ${esc(x.be)}. Keluar di titik itu berlabel BE (${a.all.breakevens} di lama, ${b.all.breakevens} di baru).`,
    `<b>Jam muncul:</b> ${pct(b.killzoneShare)} entry baru di killzone London/NY (aturannya: ${esc(x.jam)}); lama ${pct(a.killzoneShare)} karena tidak memakai filter jam.`,
  ];
  if (!b.filled) items.push(`<b>Tidak ada trade baru:</b> ${esc(x.label)} tidak membuka posisi di ${esc(d.symbol)} pada data ini.${d.symbol.startsWith('XA')
    ? ' Untuk emas dan perak, batas SL dalam pip dari skrip repo tidak diskalakan, sehingga hampir semua setup ditolak (dipertahankan seperti repo).' : ' Syarat entry-nya tidak terpenuhi di periode ini.'} Coba strategi repo lain di tabel SEMUA STRATEGI REPO.`);
  return `<ul class="cmp-impact">${items.map((x) => `<li>${x}</li>`).join('')}</ul>`;
}

function rulesHtml(d) {
  const pa = d.smc.params, pb = d.institutional.params, x = newRules(pb);
  const rows = [
    ['Aset & timeframe', 'Semua aset, semua timeframe', '28 pair forex, emas & perak; 15M (aset/TF lain tetap memakai SMC)'],
    ['Strategi', 'Aturan SMC SHARX', `${x.label} (${x.from})`],
    ['Dasar arah', `Struktur: setiap BOS / CHoCH swing & internal (pivot ${pa.swing}/${pa.internal}), tanpa skip`, x.arah],
    ['Entry', `Limit di area FVG (tanpa FVG: order block); kedaluwarsa ${pa.expiry} candle; batal bila struktur berbalik`, `Langsung di ${x.entry}`],
    ['Stop loss', `ATR band ${num(pa.sl_atr, 2)}×`, x.sl],
    ['Target', `TP1 puncak/lembah leg (50% ditutup), TP2 +${num(pa.ext, 3)}× leg`, x.target],
    ['Break-even', 'SL ke entry setelah TP1', x.be],
    ['Filter jam & frekuensi', 'Tidak ada (24 jam); satu posisi sekaligus, setup baru di setiap patahan', `${x.jam}; satu posisi sekaligus`],
    ['Batas waktu', pa.hold > 0 ? `${pa.hold} candle` : 'Tidak ada', x.waktu],
    ['Belajar AI', 'Tuner SMC: pivot, ATR band, target, cakupan swing/internal',
      'Tuner mencoba ke-9 strategi repo (+ mode break-even & TP1 untuk MTF TREND / SESSION TARGET) dan memakai yang terbaik di data uji per pair'],
  ];
  return `<table class="co-table cmp-rules"><thead><tr><th>Aspek</th><th>${NAME.smc}</th><th>${NAME.institutional}</th></tr></thead><tbody>
    ${rows.map(([k, x, y]) => `<tr><td><b>${esc(k)}</b></td><td>${esc(x)}</td><td>${esc(y)}</td></tr>`).join('')}</tbody></table>
    <div class="note">Sumber strategi baru: <a href="${esc(d.source)}" target="_blank" rel="noopener">karidasd/forex-institutional-scalper</a>. Setelan aktif tiap strategi bisa berbeda dari tabel ini setelah training AI meng-upgrade-nya (lihat "Setelan dipakai").</div>`;
}

/** Every strategy of the repository on the same candles, and its M1 scalper on the last days of M1 bars. */
function strategiesHtml(d) {
  const rows = (d.strategies || []).map((x) => {
    const r = INST_STRATEGY[x.name] || { label: x.label, from: x.script };
    const m = x.all, o = x.outOfSample;
    return `<tr class="${x.shown ? 'sel' : ''}"><td><b>${esc(r.label)}</b>${x.active ? ' <span class="tag bull" title="Strategi yang dipakai training AI untuk pair ini sekarang">AKTIF</span>' : ''}${x.shown ? ' <span class="tag info">DI CHART</span>' : ''}<small>${esc(r.from)}</small></td>
      <td>${m.trades}</td><td>${pct(m.winRate)}</td><td class="${m.expectancyR > 0 ? 'up' : m.expectancyR < 0 ? 'down' : ''}">${rr(m.expectancyR)}</td><td>${rr(m.totalR)}</td>
      <td>${num(m.profitFactor, 2)}</td><td>${o.trades ? `${pct(o.winRate)} · ${rr(o.expectancyR)}` : '–'}<small>${o.trades} trade</small></td>
      <td>${x.shown ? '' : `<button class="btn" data-show="${esc(x.name)}" title="Gambar strategi ini di chart bawah">TAMPILKAN</button>`}</td></tr>`;
  }).join('');
  const sc = d.scalper, sx = INST_STRATEGY.SCALP_M1;
  const why = !sc || sc.trades ? '' : sc.flatShare >= 0.5
    ? `Tidak ada trade: ${pct(sc.flatShare)} candle M1 dari sumber data gratis datar (high = low, satu harga per menit), jadi body, sweep dan micro-CHoCH M1 tidak terbaca. Scalper ini butuh candle broker (MT5) seperti di repo.`
    : 'Tidak ada trade: syaratnya tidak terpenuhi di periode ini (spread 1,2 pip ≤ 16% ATR M5, ADX M5 ≥ 18, body M1 besar, sweep / micro-CHoCH searah EMA M5 & M15).';
  const scalper = sc ? `<tr><td><b>${sx.label}</b> <span class="tag ghost">M1 · ${day(sc.from)} – ${day(sc.to)}</span><small>${sx.from} · BE setelah TP1</small>${why ? `<small>${why}</small>` : ''}</td>
      <td>${sc.trades}</td><td>${pct(sc.winRate)}</td><td class="${sc.expectancyR > 0 ? 'up' : sc.expectancyR < 0 ? 'down' : ''}">${rr(sc.expectancyR)}</td><td>${rr(sc.totalR)}</td>
      <td>${num(sc.profitFactor, 2)}</td><td>–<small>candle M1 terbatas 7 hari</small></td><td></td></tr>`
    : `<tr><td><b>${sx.label}</b><small>${sx.from}</small></td><td colspan="7" class="dim">candle M1 / M5 belum tersedia</td></tr>`;
  return `<table class="co-table cmp-strats"><thead><tr><th>Strategi repo</th><th>Trade</th><th>Win</th><th>Ekspektasi</th><th>Total R</th><th>PF</th><th>Data uji</th><th></th></tr></thead>
    <tbody>${rows}${scalper}</tbody></table>
    <div class="note">Setiap strategi dijalankan dengan aturannya sendiri pada candle 15M yang sama (H1 FLOW pada candle H1 dari candle itu; scalper pada candle M1 beberapa hari terakhir, spread 1,2 pip seperti repo tanpa broker).
      Training AI memilih strategi dengan hasil terbaik di data uji untuk tiap pair (AKTIF). Kode tiap strategi diuji identik dengan skrip repo-nya.</div>`;
}

function meetingsHtml(d) {
  const m = d.meetings, a = m.smc, b = m.institutional;
  return `<div class="cmp-sum">Saat strategi baru membuka posisi, strategi lama sedang memegang posisi <b>searah</b> di ${b.same} trade,
    <b>berlawanan</b> di ${b.opposite} trade, dan tidak memegang apa pun di ${b.alone} trade.
    Dari sisi lama: ${a.same} searah, ${a.opposite} berlawanan, ${a.alone} sendiri. ${m.opposedPairs ? `Ada ${m.opposedPairs} pasang posisi yang terbuka bersamaan dengan arah berlawanan.` : 'Tidak pernah terbuka bersamaan dengan arah berlawanan.'}
    ${b.sameClosed ? `Saat searah: win lama ${pct(a.sameWinRate)}, baru ${pct(b.sameWinRate)}.` : ''}</div>`;
}

function journalHtml(d) {
  const rows = d.journal.slice(0, 300);
  const dec = d.instrument?.decimals;
  const meet = (x) => (!x.meet ? '<span class="dim">sendiri</span>'
    : `${x.meet.kind === 'same' ? '<span class="up">searah</span>' : '<span class="down">berlawanan</span>'} <small>${x.strategy === 'smc' ? 'baru' : 'lama'} ${x.meet.otherDirection > 0 ? 'BUY' : 'SELL'} ${when(x.meet.otherT)}</small>`);
  return `<table class="co-table cmp-journal"><thead><tr><th>Sinyal</th><th>Strategi</th><th>Arah</th><th>Entry / SL / TP1 / TP2</th><th>Status</th><th>Hasil</th><th>Posisi lain</th></tr></thead><tbody>
    ${rows.map((x) => `<tr class="${x.strategy === 'institutional' ? 'new' : ''}" data-t="${x.created_t}">
      <td>${when(x.created_t)}<small>${x.live ? 'LIVE' : x.sample === 'oos' ? 'data uji' : 'data latih'}</small></td>
      <td>${x.strategy === 'smc' ? 'LAMA' : 'BARU'}<small>${esc(x.kind || '')}</small></td><td>${side(x.direction)}</td>
      <td>${fmtPrice(x.entry, dec)} / ${fmtPrice(x.stop, dec)} / ${x.tp1 == null ? '–' : fmtPrice(x.tp1, dec)} / ${fmtPrice(x.target, dec)}</td>
      <td>${esc(STATUS[x.status] || x.status)}<small>${esc(String(x.reason || '').slice(0, 70))}</small></td>
      <td class="${x.r > 0 ? 'up' : x.r < 0 ? 'down' : ''}">${x.r == null ? '–' : rr(x.r)}</td><td>${meet(x)}</td></tr>`).join('')}</tbody></table>
    ${d.journal.length > rows.length ? `<div class="note">${rows.length} dari ${d.journal.length} baris terbaru.</div>` : ''}`;
}

/** Mounts the comparison into `el`; show(symbol?) loads it (the last pair, or EURUSD). */
export function mountStrategyCompare(el) {
  injectStyle();
  const p = prefs();
  el.innerHTML = `<div class="cmp">
    <div class="cmp-bar"><select class="input cmp-pick" title="Pair yang dibandingkan (strategi baru: 28 pair forex, emas, perak)"></select>
      <span class="dim">15M · candle tertutup yang sama untuk kedua strategi</span>
      <button class="cmp-structure ${p.structure === false ? '' : 'active'}" title="Garis BOS/CHoCH di chart lama">BOS/CHoCH</button>
      <button class="cmp-oos" title="Perbesar ke data uji (30% terakhir)">DATA UJI</button>
      <button class="cmp-all" title="Tampilkan seluruh periode">SEMUA</button>
      <span class="cmp-state dim"></span></div>
    <div class="cmp-pane"><div class="cmp-title"><b>STRATEGI LAMA · SMC</b><span class="dim cmp-sub-smc"></span></div>
      <div class="chart-shell cmp-chart cmp-chart-smc"><div class="chart-host"></div></div></div>
    <div class="cmp-pane new"><div class="cmp-title"><b class="accent cmp-name-inst">STRATEGI BARU · INSTITUSIONAL</b><span class="dim cmp-sub-inst"></span></div>
      <div class="chart-shell cmp-chart cmp-chart-inst"><div class="chart-host"></div></div></div>
    <div class="cmp-legend"><span>Kotak hijau = zona target, merah = zona SL, garis biru = entry; bagian redup = data latih, setelah garis kuning = data uji.
      Kedua chart bergeser dan zoom bersamaan. Klik baris jurnal untuk melihat trade itu di kedua chart.</span></div>
    <div class="cmp-body"><div class="empty">Memuat perbandingan…</div></div></div>`;
  const $ = (q) => el.querySelector(q);
  let charts = null, data = null, seq = 0, syncing = false;
  const visible = () => el.offsetParent !== null;

  const makeCharts = () => {
    const old = new SmcChart($('.cmp-chart-smc .chart-host'), $('.cmp-chart-smc'));
    const neu = new SmcChart($('.cmp-chart-inst .chart-host'), $('.cmp-chart-inst'));
    const link = (a, b) => {
      a.chart.timeScale().subscribeVisibleLogicalRangeChange((r) => {
        if (r) Object.assign(a.shell.dataset, { from: r.from.toFixed(1), to: r.to.toFixed(1) });  // the candles in view
        if (syncing || !r) return;
        const now = b.chart.timeScale().getVisibleLogicalRange();
        if (now && Math.abs(now.from - r.from) < 0.01 && Math.abs(now.to - r.to) < 0.01) return;
        syncing = true;
        try { b.chart.timeScale().setVisibleLogicalRange(r); } finally { syncing = false; }
      });
      a.chart.subscribeCrosshairMove((param) => {  // the same moment on the other chart
        try {
          if (param?.time == null || !param.point) b.chart.clearCrosshairPosition();
          else b.chart.setCrosshairPosition(b.candles.coordinateToPrice(param.point.y) ?? 0, param.time, b.candles);
        } catch { /* older chart library: no shared crosshair */ }
      });
    };
    link(old, neu);
    link(neu, old);
    return { old, neu };
  };

  const focus = (t) => {
    const candles = data?.candles;
    if (!candles?.length || !charts) return;
    let i = candles.findIndex((c) => c.t >= t);
    if (i < 0) i = candles.length - 1;
    charts.old.chart.timeScale().setVisibleLogicalRange({ from: i - 50, to: i + 70 });
    el.querySelector('.cmp-pane')?.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
  };

  const render = () => {
    const d = data;
    $('.cmp-sub-smc').textContent = `${d.smc.stats.filled} posisi · win ${pct(d.smc.stats.all.winRate)} · ${rr(d.smc.stats.all.expectancyR)}/trade · ${d.smc.source} v${d.smc.version}`;
    const shown = INST_STRATEGY[d.institutional.params.strategy];
    $('.cmp-name-inst').textContent = `STRATEGI BARU · ${shown?.label || d.institutional.params.strategy || 'INSTITUSIONAL'}`;
    $('.cmp-sub-inst').textContent = `${d.institutional.stats.filled} posisi · win ${pct(d.institutional.stats.all.winRate)} · ${rr(d.institutional.stats.all.expectancyR)}/trade · ${shown?.from || ''} · ${d.institutional.source === 'pilihan' ? 'dipilih untuk dilihat' : `${d.institutional.source} v${d.institutional.version}`}`;
    $('.cmp-body').innerHTML = `<h5>RINGKASAN</h5>${summaryHtml(d)}
      <h5>STATISTIK BERDAMPINGAN</h5>${statsHtml(d)}
      <h5>DAMPAK KE CHART</h5>${impactHtml(d)}
      <h5>ATURAN TIAP STRATEGI</h5>${rulesHtml(d)}
      <h5>SEMUA STRATEGI REPO (CANDLE YANG SAMA)</h5>${strategiesHtml(d)}
      <h5>POSISI BERSAMAAN</h5>${meetingsHtml(d)}
      <h5>JURNAL GABUNGAN (TERBARU DI ATAS)</h5>${journalHtml(d)}
      <div class="note">Statistik = simulasi kedua strategi dengan setelan aktifnya pada candle yang sama; baris LIVE = jurnal trade virtual yang benar-benar tercatat.
        Hasil virtual, bukan saran investasi.</div>`;
  };

  let shownStrategy = null;  // a repository strategy chosen to be drawn (null: the one the training uses)
  const load = async (symbol, strategyName = null) => {
    const my = ++seq;
    shownStrategy = strategyName;
    $('.cmp-state').textContent = `mensimulasikan ${symbol}…`;
    try {
      const d = await api(`/api/training/compare?symbol=${encodeURIComponent(symbol)}&tf=15m${strategyName ? `&inst=${encodeURIComponent(strategyName)}` : ''}`);
      if (my !== seq) return;
      data = d;
      savePrefs({ ...prefs(), symbol: d.symbol });
      const pick = $('.cmp-pick');
      if (!pick.options.length || pick.dataset.list !== d.symbols.join()) {
        pick.innerHTML = d.symbols.map((s) => `<option>${esc(s)}</option>`).join('');
        pick.dataset.list = d.symbols.join();
      }
      pick.value = d.symbol;
      charts ||= makeCharts();
      charts.old.setData(chartData(d, d.smc.breaks));
      charts.neu.setData(chartData(d, []));
      charts.old.setLayers(prefs().structure === false ? NOTHING : STRUCTURE);
      charts.neu.setLayers(NOTHING);
      charts.old.setTrades({ split: d.split, trades: d.smc.trades });
      charts.neu.setTrades({ split: d.split, trades: d.institutional.trades });
      render();
      $('.cmp-state').textContent = '';
    } catch (e) {
      if (my !== seq) return;
      $('.cmp-state').textContent = '';
      $('.cmp-body').innerHTML = `<div class="error-box">${esc(e.message)}</div>`;
    }
  };

  $('.cmp-pick').innerHTML = FALLBACK.map((s) => `<option>${s}</option>`).join('');
  $('.cmp-pick').addEventListener('change', (e) => load(e.target.value, shownStrategy));
  $('.cmp-structure').addEventListener('click', (e) => {
    const on = !e.target.classList.contains('active');
    e.target.classList.toggle('active', on);
    savePrefs({ ...prefs(), structure: on });
    charts?.old.setLayers(on ? STRUCTURE : NOTHING);
  });
  $('.cmp-oos').addEventListener('click', () => { if (data) focus(data.split); });
  $('.cmp-all').addEventListener('click', () => charts?.old.chart.timeScale().setVisibleLogicalRange({ from: -5, to: (data?.candles.length || 0) + 8 }));
  $('.cmp-body').addEventListener('click', (e) => {
    const show = e.target.closest('[data-show]');
    if (show && data) {  // the training's own (AKTIF) one goes back to following the training on every pair
      const name = show.dataset.show;
      load(data.symbol, data.strategies?.find((x) => x.name === name)?.active ? null : name);
      return;
    }
    const row = e.target.closest('.cmp-journal tr[data-t]');
    if (row && !e.target.closest('a')) focus(Number(row.dataset.t));
  });

  return {
    /** Shows the comparison: `symbol` when given (and covered), else the last pair shown, else EURUSD. */
    show(symbol) {
      const want = String(symbol || data?.symbol || prefs().symbol || 'EURUSD').toUpperCase();
      if (!data || data.symbol !== want) load(want);
      else if (visible()) { charts?.old.reveal(); charts?.neu.reveal(); }
    },
  };
}
