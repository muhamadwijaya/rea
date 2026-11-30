"""Institutional strategy (STRATEGI BARU): the techniques of karidasd/forex-institutional-scalper, re-implemented on
SHARX's bars. Source: https://github.com/karidasd/forex-institutional-scalper (commit 5703d45, MIT per its README).

What it covers, module by module of that repository:
  * market profiler: currency strength matrix of the 8 majors from 28 pairs (H1), average daily range and its
    exhaustion, sessions and killzones (UTC), D1 / H4 / H1 trend alignment;
  * confluence scanner: Asian range and previous-day high / low liquidity sweeps (M15), session VWAP with σ bands
    (M5), change of character (M5), fair value gap retest (M5), RSI divergence (M15);
  * recommendation engine, the day-trade setup: confluence score 0–100, grade A+ / A / B, ADR filter, stop beyond the
    sweep wick or swing, TP1 = 2R, TP2 = 3.5R;
  * scalper engine, the six gates: news shield, spread vs M5 ATR, M5 regime (EMA 9/21 stack, slope, Wilder ADX), M1
    displacement and trigger (CHoCH or sweep), order flow, clean air to the D1 / W1 / session walls; TP1 = 1.8R,
    TP2 = 3R, break-even at 0.9R;
  * backtester, used by the AI training: MTF_TREND and SESSION_TARGET on M15 inside the peak London / New York
    windows, one trade a day, break-even at +1R, half closed at TP1 = 2R, the rest at TP2 = 3.5R, closed at market
    after 24 bars;
  * position sizer: lots for a risk % of the balance.

Where SHARX deliberately differs from that code (each one a correction; `exact=True` reproduces the repository for
the tests that compare both):
  * RSI divergence adds its 10 points: the recommendation engine reads the scanner's result under the key "type",
    which the scanner never sets, so in the repository the divergence never counts.
  * The backtester takes the H1 trend from H1 bars already closed: the repository's merge uses the H1 bar still
    forming, whose close lies in the future of the M15 bar (look-ahead).
  * A bar that reaches +1R and also touches the stop in force counts as the stop (the order inside one bar is unknown,
    as in SHARX's SMC rule); the repository moves the stop to entry first, which turns such a loss into 0 R.
  * A trade closed by the time limit after TP1 keeps the half already taken at TP1 (the repository counts the whole
    position at the closing price), and without the break-even move a stop hit after TP1 loses the remaining half
    (0.5 × min_rr − 0.5 R; the repository books 0.5 × min_rr as if the stop had been at entry).
  * On SHARX's live journal the newest bars count too: the repository's backtest ends 5 bars before its data and drops a
    trade still running; SHARX reads every closed bar and returns that trade as open. An MTF_TREND signal is taken only
    when the previous day's R1 / S1 pivots are known (the repository skips the pivot filter without D1 data).
  * Lot sizes convert the pip value to the account currency (the repository's fallback leaves it in the quote
    currency, e.g. yen for USDJPY).
  * Yahoo Finance gives no forex volume: the checks that need tick volume (volume surge, order-flow velocity) are
    reported as not checked, instead of reading zero volume as a dead market.
Pip sizes are the MetaTrader ones of the repository (JPY 0.01, XAU 0.10, XAG 0.01, others 0.0001) and the spread is
its fallback of 1.2 pips. Only its own instruments (28 forex pairs, gold, silver) are traded with it; other assets keep
the SMC strategy. Data: D1 and W1 are summed from SHARX's intraday bars (MarketFeed) — the repository's MetaTrader
D1 bars come from the same feed as its M15 bars, Yahoo's daily forex candles do not. Gold in the backtester: its stop
range (8–50 pips) and Asian range filter (12–45 pips) are not scaled for gold, so at today's gold volatility it hardly
ever trades there (kept as in the repository; the day-trade setup does scale gold's stop to 50–150 pips).
"""

from __future__ import annotations

import math
import time
from dataclasses import dataclass, field
from datetime import datetime, timezone

import numpy as np
import pandas as pd

from . import instruments, market_data
from .errors import EngineError
from .market_data import Bars

SOURCE = "https://github.com/karidasd/forex-institutional-scalper"
MAJORS = ("EURUSD", "GBPUSD", "USDJPY", "AUDUSD", "USDCAD", "USDCHF", "NZDUSD")
CROSSES = ("EURGBP", "EURJPY", "GBPJPY", "AUDJPY", "CADJPY", "CHFJPY", "NZDJPY", "EURAUD", "EURCAD", "EURCHF", "EURNZD",
           "GBPAUD", "GBPCAD", "GBPCHF", "GBPNZD", "AUDCAD", "AUDCHF", "AUDNZD", "CADCHF", "NZDCAD", "NZDCHF")
METALS = ("XAUUSD", "XAGUSD")
SYMBOLS = MAJORS + CROSSES + METALS
CURRENCIES = ("EUR", "USD", "GBP", "JPY", "AUD", "CAD", "CHF", "NZD")
# (key, start, end, name) in UTC; a killzone is a key with "Killzone" or "Fix"
SESSIONS = (
    ("Asian", (0, 0), (7, 0), "Sesi Asia (akumulasi / range)"),
    ("London_Killzone", (7, 0), (10, 0), "Killzone London Open"),
    ("London_Session", (7, 0), (15, 30), "Sesi London"),
    ("NY_Killzone", (12, 0), (15, 0), "Killzone New York Open"),
    ("London_NY_Overlap", (12, 0), (15, 30), "Overlap London–New York"),
    ("London_Fix", (15, 30), (16, 30), "London 4 PM Fix"),
)
GRADES = (("A+", 85), ("A", 70), ("B", 55))
MIN_QUALITY = 55
MIN_RR = 2.0
TP2_RR = 3.5
ADR_EXHAUSTED = 85.0      # profile status
ADR_BLOCK = 75.0          # the day-trade setup is skipped above this share of the ADR
MIN_SL_PIPS, MAX_SL_PIPS = 6.0, 40.0
GOLD_SL_PIPS = (50.0, 150.0)
ATR_SL_MULTIPLIER = 1.2
SPREAD_PIPS = 1.2         # the repository's spread when no broker quote is at hand
NEWS_BUFFER_MIN = 15
# scalper
MAX_SPREAD_COST_PCT = 25.0
MIN_M5_ADX = 15.0
MIN_CLEAN_AIR = 1.3
SCALP_MIN_SL = {"GBPJPY": 5.0, "GBPUSD": 4.0, "GBPAUD": 5.0, "GBPNZD": 5.0, "EURJPY": 4.0, "EURUSD": 3.0, "USDJPY": 3.0,
                "AUDJPY": 4.0, "CADJPY": 3.5, "NZDJPY": 4.0, "XAUUSD": 15.0}
SCALP_MAX_SL = {"GBPJPY": 12.0, "GBPUSD": 10.0, "GBPAUD": 12.0, "GBPNZD": 12.0, "EURJPY": 9.0, "EURUSD": 8.0, "USDJPY": 8.0,
                "AUDJPY": 9.0, "CADJPY": 8.0, "NZDJPY": 9.0, "XAUUSD": 50.0}
SCALP_DEFAULT_SL = (3.0, 8.0)
# backtester
BT_STRATEGIES = ("MTF_TREND", "SESSION_TARGET")
BT_TIMEOUT = 24           # bars an open trade may run
BT_SL_PIPS = (8.0, 50.0)
BE_MODES = ("1r", "tp1", "none")  # break-even: at +1R (the repository), only after TP1 (its research), never
TF = {"M1": "1m", "M5": "5m", "M15": "15m", "H1": "1h", "H4": "4h", "D1": "1d", "W1": "1w"}


def supported(symbol: str) -> bool:
    return str(symbol).upper() in SYMBOLS


def pip_size(symbol: str) -> float:
    s = symbol.upper()
    if "JPY" in s:
        return 0.01
    if "XAU" in s or "GOLD" in s:
        return 0.10
    if "XAG" in s or "SILVER" in s:
        return 0.01
    return 0.0001


def digits(symbol: str) -> int:
    s = symbol.upper()
    return 3 if "JPY" in s or "XAG" in s else 2 if "XAU" in s else 5


# ------------------------------------------------------------------ data access


class Feed:
    """Bars as the strategy reads them: the last `count` bars of a timeframe, the newest possibly still forming, as
    MetaTrader's copy_rates_from_pos(…, 0, count) gives them. `events`: the economic calendar (dicts with currency,
    impact, ts) for the news shield, or None when unknown."""

    def rates(self, symbol: str, tf: str, count: int) -> Bars | None:
        raise NotImplementedError

    def now(self) -> float:
        return time.time()

    def events(self) -> list[dict] | None:
        return None


def tail(b: Bars | None, n: int) -> Bars | None:
    if b is None or len(b) <= n:
        return b
    return Bars(b.time[-n:], b.open[-n:], b.high[-n:], b.low[-n:], b.close[-n:], b.volume[-n:], b.fetched_at)


def has_volume(b: Bars | None) -> bool:
    return b is not None and len(b) > 0 and bool(np.nansum(np.abs(b.volume)) > 0)


def _ema(x: np.ndarray, span: int) -> np.ndarray:
    return pd.Series(np.asarray(x, dtype=float)).ewm(span=span, adjust=False).mean().to_numpy()


def _hour(t) -> np.ndarray:
    return (np.asarray(t, dtype=np.int64) % 86400) // 3600


def _minute(t) -> np.ndarray:
    return (np.asarray(t, dtype=np.int64) % 3600) // 60


def _day(t) -> np.ndarray:
    return np.asarray(t, dtype=np.int64) // 86400


def quote(symbol: str, feed: Feed) -> dict | None:
    """Bid from the newest M15 close, ask = bid + the spread (the repository's quote without a broker)."""
    m15 = feed.rates(symbol, "M15", 2)
    if m15 is None or not len(m15):
        return None
    pip = pip_size(symbol)
    bid = float(m15.close[-1])
    return {"bid": bid, "ask": bid + SPREAD_PIPS * pip, "spread_pips": SPREAD_PIPS, "pip_size": pip, "digits": digits(symbol)}


def _trading_day(t) -> np.ndarray:
    """UTC day of each bar; Sunday's opening hours belong to Monday (the forex week opens Sunday evening UTC — in
    MetaTrader those hours are the start of Monday's bar)."""
    day = np.asarray(t, dtype=np.int64) // 86400
    return np.where((day + 3) % 7 == 6, day + 1, day)  # 1970-01-01 was a Thursday: weekday = (day + 3) % 7


def _merge(b: Bars, key: np.ndarray, start: np.ndarray) -> Bars:
    """Consecutive bars with the same key merged into one (open first, high max, low min, close last, volume sum)."""
    first = np.concatenate(([0], np.flatnonzero(np.diff(key)) + 1))
    last = np.concatenate((first[1:] - 1, [len(b) - 1]))
    return Bars(np.asarray(start[first], dtype=np.int64), b.open[first], np.maximum.reduceat(b.high, first),
                np.minimum.reduceat(b.low, first), b.close[last], np.add.reduceat(b.volume, first), b.fetched_at)


def daily(b: Bars | None) -> Bars | None:
    """Daily bars (time = 00:00 UTC of the trading day) from intraday bars of the same feed."""
    if b is None or not len(b):
        return b
    day = _trading_day(b.time)
    return _merge(b, day, day * 86400)


def weekly(d1: Bars | None) -> Bars | None:
    """Weekly bars (time = Monday 00:00 UTC) from daily bars."""
    if d1 is None or not len(d1):
        return d1
    day = np.asarray(d1.time, dtype=np.int64) // 86400
    monday = day - (day + 3) % 7
    return _merge(d1, monday, monday * 86400)


def hourly(b: Bars | None) -> Bars | None:
    """H1 bars from M15 (or shorter) bars of the same feed."""
    if b is None or not len(b):
        return b
    hour = np.asarray(b.time, dtype=np.int64) // 3600
    return _merge(b, hour, hour * 3600)


class MarketFeed(Feed):
    """SHARX's market data as the strategy reads it: M1 … H4 are Yahoo Finance's intraday bars (the newest possibly
    still forming, as MetaTrader's position 0); D1 and W1 are summed from the 4-hour bars per UTC trading day, because
    Yahoo's daily forex candles come from another quote series (their highs and lows differ from the intraday bars by
    a few pips) while the repository's D1 bars come from the same feed as its M15 bars. Bars are loaded once per
    feed, so one analysis reads one consistent snapshot."""

    def __init__(self, now: float | None = None):
        self._bars: dict[tuple[str, str], Bars | None] = {}
        self._now = now

    def now(self) -> float:
        return time.time() if self._now is None else self._now

    def prefetch(self, symbols, tf: str) -> None:
        """Download the bars of many symbols in one batch (the currency strength meter reads 28 pairs)."""
        insts = [i for i in (instruments.find(s) for s in symbols) if i is not None]
        market_data.load_many(insts, TF[tf])

    def rates(self, symbol: str, tf: str, count: int) -> Bars | None:
        key = (symbol, tf)
        if key not in self._bars:
            self._bars[key] = self._load(symbol, tf)
        return tail(self._bars[key], count)

    def _load(self, symbol: str, tf: str) -> Bars | None:
        if tf in ("D1", "W1"):
            d1 = daily(self.rates(symbol, "H4", 10 ** 6))
            return d1 if tf == "D1" else weekly(d1)
        inst = instruments.find(symbol)
        if inst is None or tf not in TF:
            return None
        try:
            return market_data.load(inst, TF[tf])
        except EngineError:
            return None  # the strategy reports missing data in its own words

    def events(self) -> list[dict] | None:
        from . import outlook  # imported here: outlook → analysis → training → this module

        found = outlook.fundamentals()
        return None if found is None else list(found.get("events") or [])


# ------------------------------------------------------------------ market profiler


def currency_strength(feed: Feed) -> dict[str, float]:
    """Strength of the 8 majors from −10 to +10: per pair 0.4 × % from its H1 EMA20 + 0.3 × ROC8 + 0.3 × ROC24,
    averaged per currency and scaled so the strongest magnitude is 10."""
    scores: dict[str, list[float]] = {c: [] for c in CURRENCIES}
    for sym in SYMBOLS:
        if sym in METALS:
            continue
        base, quote_ccy = sym[:3], sym[3:]
        b = feed.rates(sym, "H1", 50)
        if b is None or len(b) < 25:
            continue
        close = b.close
        current = close[-1]
        ema20 = _ema(close, 20)[-1]
        pct_from_ema = (current - ema20) / ema20 * 100.0
        roc_8 = (current - close[-8]) / close[-8] * 100.0 if len(close) >= 8 else 0.0
        roc_24 = (current - close[-24]) / close[-24] * 100.0 if len(close) >= 24 else 0.0
        momentum = pct_from_ema * 0.4 + roc_8 * 0.3 + roc_24 * 0.3
        scores[base].append(momentum)
        scores[quote_ccy].append(-momentum)
    raw = {c: float(np.mean(v)) if len(v) > 0 else 0.0 for c, v in scores.items()}
    top = max(abs(v) for v in raw.values()) if raw else 1.0
    top = top or 1.0
    out = {c: round(v / top * 10.0, 2) for c, v in raw.items()}
    return dict(sorted(out.items(), key=lambda kv: kv[1], reverse=True))


def divergence(symbol: str, csm: dict[str, float]) -> dict:
    """Net strength of the base over the quote currency (gold and silver: against the dollar)."""
    if symbol in METALS:
        usd = csm.get("USD", 0.0)
        net = -usd
        return {"base": symbol[:3], "quote": "USD", "base_score": round(net, 2), "quote_score": usd,
                "net": round(net, 2), "bias": "BULLISH" if net > 2.0 else "BEARISH" if net < -2.0 else "NEUTRAL"}
    base, q = symbol[:3], symbol[3:]
    b, qs = csm.get(base, 0.0), csm.get(q, 0.0)
    net = round(b - qs, 2)
    bias = ("STRONG_BULLISH" if net >= 4.0 else "BULLISH" if net >= 2.0 else "STRONG_BEARISH" if net <= -4.0
            else "BEARISH" if net <= -2.0 else "NEUTRAL")
    return {"base": base, "quote": q, "base_score": b, "quote_score": qs, "net": net, "bias": bias}


def adr_profile(symbol: str, d1: Bars | None) -> dict:
    """14-day average daily range (completed days), today's range and the share of the ADR it has used."""
    pip = pip_size(symbol)
    if d1 is None or len(d1) < 2:
        return {"adr_pips": 70.0, "today_range_pips": 30.0, "pct_consumed": 42.8, "remaining_pips": 40.0, "status": "OPTIMAL"}
    hist = slice(max(0, len(d1) - 1 - 14), len(d1) - 1)
    ranges = (d1.high[hist] - d1.low[hist]) / pip
    adr = round(float(ranges.mean()), 1)
    if adr <= 0:
        adr = 70.0
    today = round(float((d1.high[-1] - d1.low[-1]) / pip), 1)
    pct = round(today / adr * 100.0, 1)
    status = "EXHAUSTED" if pct > ADR_EXHAUSTED else "MODERATE" if pct > 55.0 else "FRESH"
    return {"adr_pips": adr, "today_range_pips": today, "pct_consumed": pct, "remaining_pips": round(max(0.0, adr - today), 1),
            "today_high": float(d1.high[-1]), "today_low": float(d1.low[-1]), "status": status}


def session_info(now: float) -> dict:
    """Sessions active at `now` (UTC); a killzone raises the day-trade score by 15 %."""
    at = datetime.fromtimestamp(now, timezone.utc)
    minute = at.hour * 60 + at.minute
    active, killzone, name = [], False, None
    for key, start, end, label in SESSIONS:
        if start[0] * 60 + start[1] <= minute <= end[0] * 60 + end[1]:
            active.append(label)
            if "Killzone" in key or "Fix" in key:
                killzone, name = True, label
    return {"utc": at.strftime("%Y-%m-%d %H:%M UTC"), "active": active or ["Di luar sesi utama"], "is_killzone": killzone,
            "killzone": name}


def htf_bias(symbol: str, feed: Feed) -> dict:
    """D1 (price vs EMA20/50), H4 and H1 (price > EMA20 > EMA50 or the reverse) trends and how many agree."""
    d1, h4, h1 = feed.rates(symbol, "D1", 40), feed.rates(symbol, "H4", 60), feed.rates(symbol, "H1", 60)
    if h4 is None or len(h4) < 30 or h1 is None or len(h1) < 30:
        return {"bias": "NEUTRAL", "d1": "NEUTRAL", "h4": "NEUTRAL", "h1": "NEUTRAL", "aligned": 0, "triple": False}
    if d1 is not None and len(d1) >= 20:
        c = d1.close
        e20 = _ema(c, 20)[-1]
        e50 = _ema(c, 50)[-1] if len(c) >= 50 else e20
        d1_trend = "BULLISH" if c[-1] > e20 else ("BEARISH" if c[-1] < e20 else "CHOP")
        if c[-1] > e20 > e50:
            d1_trend = "BULLISH"
        elif c[-1] < e20 < e50:
            d1_trend = "BEARISH"
    else:
        d1_trend = "NEUTRAL"

    def stack(b: Bars):
        c = b.close
        e20, e50 = _ema(c, 20)[-1], _ema(c, 50)[-1]
        trend = "BULLISH" if c[-1] > e20 > e50 else ("BEARISH" if c[-1] < e20 < e50 else "CHOP")
        return trend, e20, e50
    h4_trend, _, _ = stack(h4)
    h1_trend, h1_e20, h1_e50 = stack(h1)
    trends = (d1_trend, h4_trend, h1_trend)
    bull, bear = trends.count("BULLISH"), trends.count("BEARISH")
    if bull == 3:
        bias, aligned = "STRONG_BULLISH", 3
    elif bear == 3:
        bias, aligned = "STRONG_BEARISH", 3
    elif bull == 2:
        bias, aligned = "BULLISH", 2
    elif bear == 2:
        bias, aligned = "BEARISH", 2
    else:
        bias, aligned = "NEUTRAL", 0
    return {"bias": bias, "d1": d1_trend, "h4": h4_trend, "h1": h1_trend, "aligned": aligned, "triple": aligned == 3,
            "h1_ema20": round(float(h1_e20), 5), "h1_ema50": round(float(h1_e50), 5)}


# ------------------------------------------------------------------ confluence scanner


def liquidity_sweep(symbol: str, m15: Bars | None, d1: Bars | None) -> dict:
    """Judas swing: a bar of the session after Asia (the last 6 of them) wicks beyond the Asian low / high (00–07 UTC)
    or the previous day's low / high and closes back inside."""
    none = {"detected": False, "type": "NONE"}
    if m15 is None or len(m15) < 30:
        return none
    pip = pip_size(symbol)
    day, hour = _day(m15.time), _hour(m15.time)
    today = np.nonzero(day == day[-1])[0]
    if len(today) < 4:
        today = np.arange(max(0, len(m15) - 32), len(m15))
    asian = today[hour[today] < 7]
    # numpy scalars, as pandas gives them: their rounding (half to even after scaling) is the repository's
    a_high = m15.high[asian].max() if len(asian) else m15.high[today[0]]
    a_low = m15.low[asian].min() if len(asian) else m15.low[today[0]]
    pdh = pdl = None
    if d1 is not None and len(d1) >= 2:
        pdh, pdl = float(d1.high[-2]), float(d1.low[-2])
    post = today[hour[today] >= 7]
    if not len(post):
        post = today[-8:]
    latest = post[-6:]
    h, l, c = m15.high, m15.low, m15.close
    out = {"detected": False, "type": "NONE", "level": None, "wick": None, "pips": 0.0, "asian_high": round(a_high, 5),
           "asian_low": round(a_low, 5), "asian_range_pips": round((a_high - a_low) / pip, 1),
           "pdh": round(pdh, 5) if pdh else None, "pdl": round(pdl, 5) if pdl else None, "bar_t": None}

    def found(kind, level, i, wick, pips, text):
        out.update(detected=True, type=kind, level=level, wick=wick, pips=pips, bar_t=int(m15.time[i]), text=text)
        return out
    # one bar's values are plain floats (pandas' iterrows of mixed columns), the session extremes numpy scalars
    for i in latest:
        lo, cl = float(l[i]), float(c[i])
        if lo < a_low and cl > a_low:
            pips = round((a_low - lo) / pip, 1)
            return found("BULLISH_ASIAN_LOW_SWEEP", a_low, i, lo, pips,
                         f"Low Asia {a_low:.5f} disapu {pips} pip lalu close kembali di atasnya")
        if pdl and lo < pdl and cl > pdl:
            pips = round((pdl - lo) / pip, 1)
            return found("BULLISH_PDL_SWEEP", pdl, i, lo, pips, f"Low hari sebelumnya {pdl:.5f} disapu {pips} pip, ditolak naik")
    for i in latest:
        hi, cl = float(h[i]), float(c[i])
        if hi > a_high and cl < a_high:
            pips = round((hi - a_high) / pip, 1)
            return found("BEARISH_ASIAN_HIGH_SWEEP", a_high, i, hi, pips,
                         f"High Asia {a_high:.5f} disapu {pips} pip lalu close kembali di bawahnya")
        if pdh and hi > pdh and cl < pdh:
            pips = round((hi - pdh) / pip, 1)
            return found("BEARISH_PDH_SWEEP", pdh, i, hi, pips, f"High hari sebelumnya {pdh:.5f} disapu {pips} pip, ditolak turun")
    return out


def session_vwap(m5: Bars | None) -> dict:
    """VWAP of the last 120 M5 bars with ±1σ / ±2σ bands; z ≤ −0.8 = discount (buy side), z ≥ 0.8 = premium. Bars
    without volume weigh 1 (the repository's rule), so forex from Yahoo gets the time-weighted average."""
    if m5 is None or len(m5) < 20:
        return {"status": "NEUTRAL", "vwap": None, "bias": None}
    tp = (m5.high + m5.low + m5.close) / 3.0
    vol = np.where(m5.volume == 0, 1.0, m5.volume).astype(float)
    n = min(120, len(m5))
    tp_r, vol_r = tp[-n:], vol[-n:]
    cum_vol = np.cumsum(vol_r)
    vwap = np.cumsum(tp_r * vol_r) / cum_vol
    variance = np.cumsum((tp_r - vwap) ** 2 * vol_r) / cum_vol
    current, close = float(vwap[-1]), float(m5.close[-1])
    std = np.sqrt(variance)[-1]
    if std == 0 or np.isnan(std):
        std = close * 0.001
    z = (close - current) / std
    if z <= -1.8:
        zone, bias = "DEEP_DISCOUNT", "BULLISH_DISCOUNT"
    elif z <= -0.8:
        zone, bias = "DISCOUNT", "BULLISH_DISCOUNT"
    elif z >= 1.8:
        zone, bias = "DEEP_PREMIUM", "BEARISH_PREMIUM"
    elif z >= 0.8:
        zone, bias = "PREMIUM", "BEARISH_PREMIUM"
    else:
        zone, bias = "FAIR_VALUE", "NEUTRAL"
    return {"vwap": round(current, 5), "upper_2s": round(current + 2 * std, 5), "upper_1s": round(current + std, 5),
            "lower_1s": round(current - std, 5), "lower_2s": round(current - 2 * std, 5), "z": round(z, 2), "zone": zone,
            "bias": bias, "volume": has_volume(tail(m5, n))}


def structure_shift(m5: Bars | None, lookback: int = 40) -> dict:
    """Change of character on M5: the last close beyond the latest swing high / low (2 bars each side)."""
    if m5 is None or len(m5) < lookback:
        return {"detected": False, "type": "NONE", "level": None, "swing_high": None, "swing_low": None}
    h, l, c = m5.high[-lookback:], m5.low[-lookback:], m5.close[-lookback:]
    highs, lows = [], []
    for i in range(2, lookback - 2):
        if h[i] > h[i - 1] and h[i] > h[i - 2] and h[i] > h[i + 1] and h[i] > h[i + 2]:
            highs.append((i, h[i]))
        if l[i] < l[i - 1] and l[i] < l[i - 2] and l[i] < l[i + 1] and l[i] < l[i + 2]:
            lows.append((i, l[i]))
    kind, level = "NONE", None
    if highs and c[-1] > highs[-1][1] and highs[-1][0] < lookback - 1:
        kind, level = "BULLISH_CHOCH", highs[-1][1]
    if kind == "NONE" and lows and c[-1] < lows[-1][1] and lows[-1][0] < lookback - 1:
        kind, level = "BEARISH_CHOCH", lows[-1][1]
    return {"detected": kind != "NONE", "type": kind, "level": round(level, 5) if level else None,
            "swing_high": round(highs[-1][1], 5) if highs else None, "swing_low": round(lows[-1][1], 5) if lows else None}


def fair_value_gap(m5: Bars | None) -> dict:
    """The latest 3-candle gap of the last 15 M5 bars that the current close is testing (0.1 % tolerance)."""
    if m5 is None or len(m5) < 15:
        return {"active": False, "type": "NONE"}
    h, l = m5.high[-15:], m5.low[-15:]
    close = float(m5.close[-1])
    tested = []
    for i in range(2, 14):
        if l[i] > h[i - 2]:
            top, bottom = l[i], h[i - 2]
            if bottom <= close <= top * 1.001:
                tested.append(("BULLISH_FVG_TEST", top, bottom))
        elif h[i] < l[i - 2]:
            top, bottom = l[i - 2], h[i]
            if bottom * 0.999 <= close <= top:
                tested.append(("BEARISH_FVG_TEST", top, bottom))
    if not tested:
        return {"active": False, "type": "NONE"}
    kind, top, bottom = tested[-1]
    return {"active": True, "type": kind, "top": round(top, 5), "bottom": round(bottom, 5),
            "mid": round((top + bottom) / 2.0, 5)}


def rsi_divergence(m15: Bars | None, period: int = 14) -> dict:
    """RSI(14) on M15 and a regular divergence over the last 20 bars (price beyond the earlier extreme, RSI not)."""
    if m15 is None or len(m15) < period + 15:
        return {"rsi": 50.0, "divergence": "NONE"}
    close = pd.Series(np.asarray(m15.close, dtype=float))
    delta = close.diff()
    gain = delta.clip(lower=0)
    loss = -1 * delta.clip(upper=0)
    avg_gain = gain.ewm(alpha=1 / period, adjust=False).mean()
    avg_loss = loss.ewm(alpha=1 / period, adjust=False).mean()
    rsi = 100 - (100 / (1 + avg_gain / avg_loss.replace(0, 1e-9)))
    rc, rr = close.tail(20).to_numpy(), rsi.tail(20).to_numpy()
    kind = "NONE"
    if rc[-1] < np.min(rc[:-5]) and rr[-1] > np.min(rr[:-5]) and rr[-1] < 45:
        kind = "BULLISH_DIVERGENCE"
    elif rc[-1] > np.max(rc[:-5]) and rr[-1] < np.max(rr[:-5]) and rr[-1] > 55:
        kind = "BEARISH_DIVERGENCE"
    return {"rsi": round(float(rsi.iloc[-1]), 1), "divergence": kind}


# ------------------------------------------------------------------ the day-trade setup (recommendation engine)


def _grade(score: int) -> str:
    return next((g for g, floor in GRADES if score >= floor), "B")


def day_trade(symbol: str, feed: Feed, csm: dict[str, float] | None = None, now: float | None = None,
              exact: bool = False) -> dict:
    """The day-trade setup of `symbol` now: the confluences on each side with their points, the winning side when it
    scores at least 55 and the ADR is not used up, and the trade (market entry, stop, TP1 = 2R, TP2 = 3.5R).
    Returns {"setup": dict | None, "why": reason when there is none, "buy": …, "sell": …, components}."""
    now = feed.now() if now is None else now
    q = quote(symbol, feed)
    out = {"symbol": symbol, "setup": None, "why": None}
    if q is None:
        out["why"] = "tidak ada data harga"
        return out
    pip = q["pip_size"]
    d1 = feed.rates(symbol, "D1", 25)
    m15 = feed.rates(symbol, "M15", 100)
    m5 = feed.rates(symbol, "M5", 100)
    if m15 is None or len(m15) < 30 or m5 is None or len(m5) < 30:
        out["why"] = "data M15 / M5 belum cukup"
        return out
    csm = csm if csm is not None else currency_strength(feed)
    session = session_info(now)
    div = divergence(symbol, csm)
    adr = adr_profile(symbol, d1)
    htf = htf_bias(symbol, feed)
    sweep = liquidity_sweep(symbol, m15, d1)
    vwap = session_vwap(m5)
    choch = structure_shift(m5)
    fvg = fair_value_gap(m5)
    rsi = rsi_divergence(m15)
    atr_price = float((m15.high[-14:] - m15.low[-14:]).mean())
    out.update(csm=csm, divergence=div, adr=adr, htf=htf, sweep=sweep, vwap=vwap, choch=choch, fvg=fvg, rsi=rsi,
               session=session, atr_pips=round(atr_price / pip, 1))

    bull, bear, bull_why, bear_why = 0, 0, [], []
    net = div["net"]
    if net >= 3.5:
        pts = min(30, int(abs(net) * 4.0))
        bull += pts
        bull_why.append((pts, f"Arus dana: {div['base']} kuat vs {div['quote']} lemah (divergensi +{net})"))
    elif net <= -3.5:
        pts = min(30, int(abs(net) * 4.0))
        bear += pts
        bear_why.append((pts, f"Arus dana: {div['base']} lemah vs {div['quote']} kuat (divergensi {net})"))
    if "BULLISH" in sweep.get("type", ""):
        bull += 25
        bull_why.append((25, f"Liquidity grab: {sweep['text']}"))
    elif "BEARISH" in sweep.get("type", ""):
        bear += 25
        bear_why.append((25, f"Liquidity grab: {sweep['text']}"))
    if choch["type"] == "BULLISH_CHOCH":
        bull += 20
        bull_why.append((20, f"CHoCH bullish M5 menembus {choch['level']}"))
    elif choch["type"] == "BEARISH_CHOCH":
        bear += 20
        bear_why.append((20, f"CHoCH bearish M5 menembus {choch['level']}"))
    if vwap.get("bias") == "BULLISH_DISCOUNT":
        bull += 15
        bull_why.append((15, f"Harga di {vwap['zone']} VWAP sesi ({vwap['vwap']}, z {vwap['z']})"))
    elif vwap.get("bias") == "BEARISH_PREMIUM":
        bear += 15
        bear_why.append((15, f"Harga di {vwap['zone']} VWAP sesi ({vwap['vwap']}, z {vwap['z']})"))
    if fvg["type"] == "BULLISH_FVG_TEST":
        bull += 15
        bull_why.append((15, f"Retest FVG bullish M5 {fvg['bottom']}–{fvg['top']}"))
    elif fvg["type"] == "BEARISH_FVG_TEST":
        bear += 15
        bear_why.append((15, f"Retest FVG bearish M5 {fvg['bottom']}–{fvg['top']}"))
    bull_pen, bear_pen = [], []  # points taken from a side against the higher timeframes (shown, not reasons)
    if htf["triple"]:
        if "BULLISH" in htf["bias"]:
            bull += 20
            bull_why.append((20, "D1, H4 dan H1 searah naik"))
            if bear:
                bear_pen.append((-min(bear, 30), "D1, H4 dan H1 naik: melawan sell (−30)"))
            bear = max(0, bear - 30)
        elif "BEARISH" in htf["bias"]:
            bear += 20
            bear_why.append((20, "D1, H4 dan H1 searah turun"))
            if bull:
                bull_pen.append((-min(bull, 30), "D1, H4 dan H1 turun: melawan buy (−30)"))
            bull = max(0, bull - 30)
    elif htf["bias"] in ("BULLISH", "STRONG_BULLISH"):
        bull += 12
        bull_why.append((12, "2 dari 3 timeframe besar (D1/H4/H1) naik"))
        if bear:
            bear_pen.append((-min(bear, 15), "2 dari 3 timeframe besar naik: melawan sell (−15)"))
        bear = max(0, bear - 15)
    elif htf["bias"] in ("BEARISH", "STRONG_BEARISH"):
        bear += 12
        bear_why.append((12, "2 dari 3 timeframe besar (D1/H4/H1) turun"))
        if bull:
            bull_pen.append((-min(bull, 15), "2 dari 3 timeframe besar turun: melawan buy (−15)"))
        bull = max(0, bull - 15)
    if not exact:  # the repository reads this under a key the scanner never sets: there it never counts
        if rsi["divergence"] == "BULLISH_DIVERGENCE":
            bull += 10
            bull_why.append((10, "Divergensi RSI bullish M15"))
        elif rsi["divergence"] == "BEARISH_DIVERGENCE":
            bear += 10
            bear_why.append((10, "Divergensi RSI bearish M15"))
    if session["is_killzone"]:
        bull, bear = int(bull * 1.15), int(bear * 1.15)
    bull, bear = min(100, bull), min(100, bear)
    boost = 1.15 if session["is_killzone"] else None
    out["buy"] = {"score": bull, "reasons": [{"points": p, "text": t} for p, t in bull_why],
                  "penalties": [{"points": p, "text": t} for p, t in bull_pen], "killzone": boost}
    out["sell"] = {"score": bear, "reasons": [{"points": p, "text": t} for p, t in bear_why],
                   "penalties": [{"points": p, "text": t} for p, t in bear_pen], "killzone": boost}
    if bull >= bear and bull >= MIN_QUALITY:
        direction, score, why = "BUY", bull, bull_why
    elif bear > bull and bear >= MIN_QUALITY:
        direction, score, why = "SELL", bear, bear_why
    else:
        out["why"] = f"skor tertinggi {max(bull, bear)} di bawah {MIN_QUALITY}"
        return out
    if adr["pct_consumed"] > ADR_BLOCK:
        out["why"] = f"ADR sudah terpakai {adr['pct_consumed']}% (> {ADR_BLOCK:.0f}%)"
        return out

    entry = q["ask"] if direction == "BUY" else q["bid"]
    up = direction == "BUY"
    if up:
        ref = sweep.get("wick") or choch.get("swing_low") or (entry - atr_price * ATR_SL_MULTIPLIER)
        raw_sl = ref - atr_price * 0.3
        sl_pips = round((entry - raw_sl) / pip, 1)
    else:
        ref = sweep.get("wick") or choch.get("swing_high") or (entry + atr_price * ATR_SL_MULTIPLIER)
        raw_sl = ref + atr_price * 0.3
        sl_pips = round((raw_sl - entry) / pip, 1)
    lo, hi = GOLD_SL_PIPS if "XAU" in symbol else (MIN_SL_PIPS, MAX_SL_PIPS)
    sl_pips = max(lo, min(hi, sl_pips))
    tp1_pips, tp2_pips = round(sl_pips * MIN_RR, 1), round(sl_pips * TP2_RR, 1)
    sign = 1 if up else -1
    dg = q["digits"]
    stop = round(entry - sign * sl_pips * pip, dg)
    tp1, tp2 = round(entry + sign * tp1_pips * pip, dg), round(entry + sign * tp2_pips * pip, dg)
    if sweep["detected"]:
        name = "Liquidity Sweep + " + sweep["type"].replace("_", " ").title()
    elif fvg["active"]:
        name = "Retest FVG (imbalance)"
    elif vwap.get("bias") != "NEUTRAL":
        name = "Perpanjangan nilai VWAP sesi"
    else:
        name = "Setup konfluensi institusional"
    out["setup"] = {
        "direction": direction, "name": name, "score": score, "grade": _grade(score), "entry": entry, "stop": stop,
        "tp1": tp1, "tp2": tp2, "sl_pips": sl_pips, "tp1_pips": tp1_pips, "tp2_pips": tp2_pips,
        "rr": [round(tp1_pips / sl_pips, 2), round(tp2_pips / sl_pips, 2)], "be_at_r": 1.0,
        "order": "MARKET" if abs(q["spread_pips"]) < 2.5 else "LIMIT", "spread_pips": q["spread_pips"],
        "reasons": [{"points": p, "text": t} for p, t in why],
        "invalidation": f"Close candle H1 / M15 {'di bawah' if up else 'di atas'} {stop} membatalkan setup.",
        "session": session["killzone"] or "Sesi biasa",
    }
    return out


# ------------------------------------------------------------------ the scalper (six gates)


def wilder_adx(h: np.ndarray, l: np.ndarray, c: np.ndarray, period: int = 14) -> np.ndarray:
    """Wilder's ADX with the RMA seeded by the mean of the first `period` values (the scalper's version)."""
    n = len(h)
    tr, pdm, mdm = np.zeros(n), np.zeros(n), np.zeros(n)
    for i in range(1, n):
        tr[i] = max(h[i] - l[i], abs(h[i] - c[i - 1]), abs(l[i] - c[i - 1]))
        up, down = h[i] - h[i - 1], l[i - 1] - l[i]
        pdm[i] = up if (up > down and up > 0) else 0.0
        mdm[i] = down if (down > up and down > 0) else 0.0
    alpha = 1.0 / period

    def rma(arr):
        out = np.zeros(n)
        if n > period:
            out[period] = arr[1:period + 1].mean()
            for i in range(period + 1, n):
                out[i] = out[i - 1] * (1.0 - alpha) + arr[i] * alpha
        return out
    atr_s, pdm_s, mdm_s = rma(tr), rma(pdm), rma(mdm)
    with np.errstate(divide="ignore", invalid="ignore"):
        plus = np.where(atr_s > 0, 100.0 * pdm_s / atr_s, 0.0)
        minus = np.where(atr_s > 0, 100.0 * mdm_s / atr_s, 0.0)
        denom = plus + minus
        dx = np.where(denom > 0, 100.0 * np.abs(plus - minus) / denom, 0.0)
    return rma(dx)


def wilder_atr(b: Bars | None, period: int) -> float:
    """True ATR with Wilder's RMA seeded by the mean of the first `period` true ranges, over the last 60 bars."""
    b = tail(b, max(period + 10, 60))
    if b is None or len(b) < period + 1:
        return 0.0
    h, l, c = b.high, b.low, b.close
    tr = np.maximum(h[1:] - l[1:], np.maximum(np.abs(h[1:] - c[:-1]), np.abs(l[1:] - c[:-1])))
    alpha = 1.0 / period
    atr = float(tr[:period].mean())
    for v in tr[period:]:
        atr = atr * (1.0 - alpha) + v * alpha
    return float(atr)


def _swing(arr: np.ndarray, lookback: int, high: bool) -> float:
    """Most recent 3-bar pivot within the lookback, else the extreme of the window."""
    for i in range(len(arr) - 2, max(0, len(arr) - lookback - 2), -1):
        if (arr[i] > arr[i - 1] and arr[i] > arr[i + 1]) if high else (arr[i] < arr[i - 1] and arr[i] < arr[i + 1]):
            return float(arr[i])
    return float(arr.max() if high else arr.min())


def news_shield(symbol: str, events: list[dict] | None, now: float, buffer_min: int = NEWS_BUFFER_MIN) -> dict:
    """High-impact releases of the pair's currencies (gold / silver: USD) within ±15 minutes of now."""
    if events is None:
        return {"checked": False, "blocked": False, "text": "kalender ekonomi tidak tersedia"}
    s = "".join(ch for ch in symbol.upper() if ch.isalpha())[:6]
    currencies = ["USD"] if ("XAU" in s or "XAG" in s) else [s[:3], s[3:6]]
    for cur in currencies:
        for e in events:
            if str(e.get("impact", "")).lower() == "high" and str(e.get("currency", "")).upper() == cur:
                diff = float(e["ts"]) - now
                if -buffer_min * 60 <= diff <= buffer_min * 60:
                    mins = round(diff / 60.0, 1)
                    when = f"dalam {mins:.0f} menit" if mins >= 0 else f"rilis {abs(mins):.0f} menit lalu"
                    return {"checked": True, "blocked": True, "text": f"Berita besar {cur} '{e.get('title', '')}' {when}"}
    return {"checked": True, "blocked": False, "text": "tidak ada berita besar ±15 menit"}


def order_flow(symbol: str, feed: Feed) -> dict | None:
    """M1 tick velocity (volume vs its 10-bar mean), displacement (body vs 14-bar range mean), buyer delta and the
    state: SURGE, EXPANDING, NORMAL or CHOP. Without volume only the range part of CHOP can be read."""
    m1 = feed.rates(symbol, "M1", 25)
    if m1 is None or len(m1) < 15:
        return None
    pip = pip_size(symbol)
    o, h, l, c, v = m1.open[-1], m1.high[-1], m1.low[-1], m1.close[-1], m1.volume
    volume = has_volume(m1)
    avg10 = float(np.mean(v[-10:]))
    velocity = round(float(v[-1]) / max(1.0, avg10), 2) if volume else None
    rng = h - l
    rng_pips = round(float(rng / pip), 1)
    body = abs(c - o)
    atr14 = float((m1.high[-14:] - m1.low[-14:]).mean())
    displacement = round(float(body / max(1e-6, atr14)), 2)
    buyer = round(float((c - l) / rng * 100.0), 1) if rng > 0 else 50.0
    if volume and velocity >= 1.75 and displacement >= 1.1:
        state = "SURGE"
    elif volume and velocity >= 1.15 and displacement >= 0.8:
        state = "EXPANDING"
    elif (volume and velocity <= 0.65) or rng_pips <= 0.5:
        state = "CHOP"
    else:
        state = "NORMAL"
    return {"volume": volume, "velocity": velocity, "range_pips": rng_pips, "body_pips": round(float(body / pip), 1),
            "displacement": displacement, "buyer_pct": buyer, "seller_pct": round(100.0 - buyer, 1),
            "delta": "BULLISH" if buyer >= 60.0 else "BEARISH" if buyer <= 40.0 else "BALANCED", "state": state}


def htf_walls(symbol: str, feed: Feed) -> dict:
    """Previous day high / low and its R1 / S1 pivots, previous week high / low, the last 6 hours (M15) high / low."""
    d1, w1, m15 = feed.rates(symbol, "D1", 10), feed.rates(symbol, "W1", 5), feed.rates(symbol, "M15", 48)
    highs, lows = [], []
    if d1 is not None and len(d1) >= 2:
        ph, pl, pc = float(d1.high[-2]), float(d1.low[-2]), float(d1.close[-2])
        highs.append(ph)
        lows.append(pl)
        p = (ph + pl + pc) / 3.0
        highs.append(2 * p - pl)
        lows.append(2 * p - ph)
    if w1 is not None and len(w1) >= 2:
        highs.append(float(w1.high[-2]))
        lows.append(float(w1.low[-2]))
    if m15 is not None and len(m15) >= 20:
        highs.append(float(m15.high[-24:].max()))
        lows.append(float(m15.low[-24:].min()))
    return {"highs": highs, "lows": lows}


def scalp(symbol: str, feed: Feed, now: float | None = None, exact: bool = False) -> dict:
    """The M1 / M5 scalp through the six gates. Returns {"setup": dict | None, "gates": [{gate, ok, detail}], "why"}:
    the gates passed so far and, when one fails, which and why."""
    now = feed.now() if now is None else now
    gates: list[dict] = []
    out = {"symbol": symbol, "setup": None, "why": None, "gates": gates}

    def stop(why: str):
        out["why"] = why
        return out
    q = quote(symbol, feed)
    if q is None:
        return stop("tidak ada data harga")
    pip, spread = q["pip_size"], q["spread_pips"]
    m15, m5, m1 = feed.rates(symbol, "M15", 60), feed.rates(symbol, "M5", 80), feed.rates(symbol, "M1", 100)
    if m5 is None or len(m5) < 30 or m1 is None or len(m1) < 30:
        return stop("data M5 / M1 belum cukup")
    news = news_shield(symbol, feed.events(), now)
    gates.append({"gate": "0. News shield", "ok": not news["blocked"], "detail": news["text"]})
    if news["blocked"]:
        return stop(news["text"])
    if m15 is None or len(m15) < 20:
        return stop("data M15 belum cukup")
    e9, e21 = _ema(m15.close, 9)[-1], _ema(m15.close, 21)[-1]
    m15_bull, m15_bear = e9 > e21, e9 < e21
    gates.append({"gate": "1. Tren M15", "ok": bool(m15_bull or m15_bear), "detail": f"EMA9 {'>' if m15_bull else '<' if m15_bear else '='} EMA21"})

    h5, l5, c5 = m5.high, m5.low, m5.close
    tr5 = np.maximum(h5 - l5, np.fmax(np.abs(h5 - np.r_[np.nan, c5[:-1]]), np.abs(l5 - np.r_[np.nan, c5[:-1]])))
    tr5[0] = h5[0] - l5[0]
    m5_atr = float(tr5[-14:].mean())
    m5_atr_pips = m5_atr / pip
    if m5_atr_pips <= 0.1:
        return stop("ATR M5 terlalu kecil")
    cost = round(spread / m5_atr_pips * 100.0, 1)
    ok = cost <= MAX_SPREAD_COST_PCT
    gates.append({"gate": "2. Spread vs ATR", "ok": ok, "detail": f"spread {spread:.1f} pip = {cost:.1f}% ATR M5 ({m5_atr_pips:.1f} pip)"})
    if not ok:
        return stop(f"spread {cost}% dari ATR M5 (maks {MAX_SPREAD_COST_PCT:.0f}%)")

    ema9, ema21 = _ema(c5, 9), _ema(c5, 21)
    adx = float(wilder_adx(h5, l5, c5, 14)[-1])
    slope = (ema9[-1] - ema9[-4]) / (3 * pip)
    m5_bull = c5[-1] > ema9[-1] > ema21[-1] and slope >= 0.15 and adx >= MIN_M5_ADX
    m5_bear = c5[-1] < ema9[-1] < ema21[-1] and slope <= -0.15 and adx >= MIN_M5_ADX
    gates.append({"gate": "3. Rezim M5", "ok": bool(m5_bull or m5_bear), "detail": f"slope {slope:+.2f} pip/bar · ADX Wilder {adx:.1f}"})
    if not (m5_bull or m5_bear):
        return stop("M5 tidak trending (EMA9/21, slope ≥ 0,15 pip, ADX ≥ 15)")

    o1, h1, l1, c1, v1 = m1.open, m1.high, m1.low, m1.close, m1.volume
    prev, prev2 = -2, -3
    price = float(c1[-1])
    m1_atr = wilder_atr(m1, 10)
    if m1_atr <= 0:
        m1_atr = float((h1[-10:] - l1[-10:]).mean())
    body = abs(float(c1[prev]) - float(o1[prev]))
    displaced = body >= m1_atr * 0.60
    volume = has_volume(tail(m1, 13))
    avg_vol = float(v1[-13:-1].mean())
    vol_ratio = round(float(v1[prev]) / max(1.0, avg_vol), 2)
    surge = volume and vol_ratio >= 1.20
    recent_high, recent_low = float(h1[-14:-2].max()), float(l1[-14:-2].min())
    swing_high, swing_low = _swing(h1[-15:], 8, True), _swing(l1[-15:], 8, False)
    bull_fvg, bear_fvg = l1[prev] > h1[-4], h1[prev] < l1[-4]

    direction, kind, score, reasons = None, "", 80, []
    bull_choch = price > swing_high and c1[prev] <= o1[prev]
    low_sweep = l1[prev] <= recent_low and c1[prev] > o1[prev]
    if m5_bull and m15_bull and (bull_choch or low_sweep) and displaced:
        direction = "BUY"
        reasons.append(f"Tiga timeframe searah: trigger M1 + ekspansi M5 ({slope:+.1f} pip) + M15 bullish")
        if low_sweep:
            kind, score = "Sweep likuiditas M1 + displacement", score + 12
            reasons.append(f"Low M1 {recent_low:.5f} disapu lalu ditolak naik")
        else:
            kind, score = "Breakout CHoCH struktural M1", score + 10
            reasons.append(f"CHoCH M1 di atas swing high {swing_high:.5f}")
        if bull_fvg:
            score += 5
            reasons.append("Didukung FVG bullish M1")
        if surge:
            score += 5
            reasons.append(f"Lonjakan volume {vol_ratio:.1f}× rata-rata")
    bear_choch = price < swing_low and c1[prev] >= o1[prev]
    high_sweep = h1[prev] >= recent_high and c1[prev] < o1[prev]
    if direction is None and m5_bear and m15_bear and (bear_choch or high_sweep) and displaced:
        direction = "SELL"
        reasons.append(f"Tiga timeframe searah: trigger M1 + ekspansi M5 ({slope:+.1f} pip) + M15 bearish")
        if high_sweep:
            kind, score = "Sweep likuiditas M1 + displacement", score + 12
            reasons.append(f"High M1 {recent_high:.5f} disapu lalu ditolak turun")
        else:
            kind, score = "Breakdown CHoCH struktural M1", score + 10
            reasons.append(f"CHoCH M1 di bawah swing low {swing_low:.5f}")
        if bear_fvg:
            score += 5
            reasons.append("Didukung FVG bearish M1")
        if surge:
            score += 5
            reasons.append(f"Lonjakan volume {vol_ratio:.1f}× rata-rata")
    detail = f"body {body / pip:.1f} pip vs ATR M1 {m1_atr / pip:.1f} pip" + ("" if volume else " · volume: tidak dicek (data tanpa volume)")
    gates.append({"gate": "4. Displacement M1", "ok": bool(displaced), "detail": detail})
    gates.append({"gate": "5. Trigger struktur", "ok": direction is not None, "detail": kind or "tidak ada CHoCH / sweep M1 searah"})
    if direction is None:
        return stop("tidak ada trigger M1 searah dengan M5 dan M15" if displaced else "candle M1 terakhir tanpa displacement")

    flow = order_flow(symbol, feed)
    if exact and flow is not None and not flow["volume"]:
        flow = dict(flow, state="CHOP")  # the repository reads zero volume as a dead market
    if flow is not None and flow["state"] == "CHOP":
        gates.append({"gate": "5.5 Order flow", "ok": False, "detail": "pasar mati / squeeze"})
        return stop("order flow: pasar mati (CHOP)")
    if flow is not None and flow["state"] in ("SURGE", "EXPANDING"):
        score += 3
        reasons.append(f"Order flow {flow['state']} ({flow['velocity']:.1f}× kecepatan)")
    gates.append({"gate": "5.5 Order flow", "ok": True, "detail": (flow["state"] if flow else "data tidak tersedia")
                  + ("" if flow is None or flow["volume"] else " (tanpa volume: hanya range dicek)")})

    up = direction == "BUY"
    entry = q["ask"] if up else q["bid"]
    lo_sl, hi_sl = SCALP_MIN_SL.get(symbol, SCALP_DEFAULT_SL[0]), SCALP_MAX_SL.get(symbol, SCALP_DEFAULT_SL[1])
    if up:
        sl_raw = min(float(l1[prev]), float(l1[prev2])) - m1_atr * 0.2
        sl_pips = max(lo_sl, min(hi_sl, round((entry - sl_raw) / pip, 1)))
    else:
        sl_raw = max(float(h1[prev]), float(h1[prev2])) + m1_atr * 0.2 + spread * pip
        sl_pips = max(lo_sl, min(hi_sl, round((sl_raw - entry) / pip, 1)))
    sign, dg = (1 if up else -1), q["digits"]
    tp1_pips, tp2_pips = round(sl_pips * 1.8, 1), round(sl_pips * 3.0, 1)
    stop_px = round(entry - sign * sl_pips * pip, dg)
    tp1, tp2 = round(entry + sign * tp1_pips * pip, dg), round(entry + sign * tp2_pips * pip, dg)
    be = round(entry + sign * sl_pips * 0.9 * pip, dg)

    walls = htf_walls(symbol, feed)
    distance = 999.0
    ahead = [w for w in walls["highs"] if w > entry] if up else [w for w in walls["lows"] if w < entry]
    if ahead:
        wall = min(ahead) if up else max(ahead)
        distance = (wall - entry) / pip if up else (entry - wall) / pip
        ok = distance >= sl_pips * MIN_CLEAN_AIR
        gates.append({"gate": "6. Clean air (D1/W1)", "ok": ok, "detail": f"{distance:.1f} pip ke dinding {wall:.5f} = {distance / sl_pips:.1f}× SL"})
        if not ok:
            return stop(f"dinding HTF terlalu dekat ({distance:.1f} pip < {MIN_CLEAN_AIR}× SL)")
        reasons.append(f"Clean air: {distance:.1f} pip ke dinding {wall:.5f}")
    else:
        gates.append({"gate": "6. Clean air (D1/W1)", "ok": True, "detail": "tidak ada dinding di depan"})
        reasons.append("Clean air: tidak ada dinding HTF di depan")
    out["setup"] = {
        "direction": direction, "name": kind, "score": min(score, 105),
        "grade": "A+" if score >= 90 else "A", "entry": entry, "stop": stop_px, "tp1": tp1, "tp2": tp2, "be": be,
        "sl_pips": sl_pips, "tp1_pips": tp1_pips, "tp2_pips": tp2_pips, "be_pips": round(sl_pips * 0.9, 1), "rr": [1.8, 3.0],
        "spread_pips": spread, "spread_cost_pct": cost, "m5_adx": round(adx, 1), "m1_atr_pips": round(m1_atr / pip, 1),
        "reasons": reasons, "duration": "3–15 menit",
    }
    return out


# ------------------------------------------------------------------ position sizer


def lot_size(sl_pips: float, balance: float, risk_pct: float, pip_value: float, step: float = 0.01,
             minimum: float = 0.01) -> dict:
    """Lots so that the stop costs `risk_pct` % of the balance; rounded down to the lot step (never above the risk)."""
    risk = round(balance * risk_pct / 100.0, 2)
    if pip_value <= 0 or sl_pips <= 0:
        return {"lots": minimum, "risk": risk, "pip_value": 0.0}
    lots = math.floor(risk / (sl_pips * pip_value) / step + 1e-9) * step
    lots = round(max(minimum, lots), 2)
    return {"lots": lots, "risk": round(lots * pip_value * sl_pips, 2), "pip_value": round(pip_value, 4),
            "risk_per_pip": round(lots * pip_value, 4)}


def pip_value(symbol: str, spec: dict, price: float) -> float | None:
    """Value of one pip of one lot in the account currency (SHARX contract spec: size, convert, cross rate)."""
    raw = pip_size(symbol) * float(spec["size"])
    convert = spec.get("convert")
    if convert == "same":
        return raw
    if convert == "per_price":
        return raw / price if price > 0 else None
    if convert == "cents":
        return raw * 0.01
    rate = spec.get("rate")
    return raw * rate if rate else None


# ------------------------------------------------------------------ the plan (PLAN tab, JARVIS, AI analysis)

CSM_TTL = 60.0  # the strength meter is shared by every pair; recomputed at most once a minute
_csm_cache: dict = {}


def _plain(x):
    """JSON-safe copy: numpy scalars to Python numbers, tuples to lists, NaN to None."""
    if isinstance(x, dict):
        return {str(k): _plain(v) for k, v in x.items()}
    if isinstance(x, (list, tuple)):
        return [_plain(v) for v in x]
    if isinstance(x, np.bool_):
        return bool(x)
    if isinstance(x, np.integer):
        return int(x)
    if isinstance(x, (float, np.floating)):
        v = float(x)
        return v if math.isfinite(v) else None
    return x


def strength(feed: Feed) -> dict[str, float]:
    """currency_strength of the 28 pairs, downloaded in one batch and kept for CSM_TTL seconds."""
    hit = _csm_cache.get("value")
    if hit and hit[0] > time.time():
        return hit[1]
    if isinstance(feed, MarketFeed):
        feed.prefetch([x for x in SYMBOLS if x not in METALS], "H1")
    value = currency_strength(feed)
    _csm_cache["value"] = (time.time() + CSM_TTL, value)
    return value


def _sizing(symbol: str, setup: dict | None, spec: dict | None, balance: float, risk_pct: float) -> dict | None:
    if not setup or not spec:
        return None
    value = pip_value(symbol, spec, float(setup["entry"]))
    if not value:
        return {"account": spec.get("account"), "pipValue": None, "note": "nilai pip tidak bisa dihitung (kurs silang belum ada)"}
    return {"account": spec.get("account"), "balance": balance, "riskPct": risk_pct, "pipValue": round(value, 4),
            **lot_size(float(setup["sl_pips"]), balance, risk_pct, value, float(spec.get("step") or 0.01),
                       float(spec.get("min") or 0.01))}


def plan(symbol: str, feed: Feed | None = None, spec: dict | None = None, balance: float = 10000.0,
         risk_pct: float = 1.0) -> dict:
    """Everything the strategy says about `symbol` now: the market profile (sessions, ADR, D1/H4/H1 bias, currency
    strength and divergence), the day-trade setup with every confluence and its points, the scalp through its six
    gates, and lots for `risk_pct` % of `balance` (`spec`: SHARX's contract spec with the cross rate)."""
    symbol = symbol.upper()
    if not supported(symbol):
        return {"symbol": symbol, "supported": False, "source": SOURCE,
                "why": "strategi institusional hanya untuk 28 pair forex utama/silang, emas (XAUUSD) dan perak (XAGUSD)"}
    feed = feed or MarketFeed()
    now = feed.now()
    q = quote(symbol, feed)
    csm = strength(feed)
    day = day_trade(symbol, feed, csm=csm, now=now)
    sc = scalp(symbol, feed, now=now)
    setup = day.get("setup")
    best = setup or sc.get("setup")
    notes = []
    if not has_volume(feed.rates(symbol, "M5", 100)):
        notes.append("Yahoo Finance tidak memberi volume forex: VWAP memakai bobot rata, cek volume order flow tidak dipakai.")
    if feed.events() is None:
        notes.append("Kalender ekonomi belum dimuat: news shield belum bisa mengecek berita besar.")
    direction = 0 if best is None else (1 if best["direction"] == "BUY" else -1)
    if setup:
        text = (f"{setup['direction']} {symbol} · {setup['name']} · skor {setup['score']} ({setup['grade']}) · entry "
                f"{setup['entry']} · SL {setup['stop']} · TP1 {setup['tp1']} · TP2 {setup['tp2']}")
    elif sc.get("setup"):
        x = sc["setup"]
        text = f"Scalp {x['direction']} {symbol} · {x['name']} · entry {x['entry']} · SL {x['stop']} · TP1 {x['tp1']} · TP2 {x['tp2']}"
    else:
        text = f"Belum ada setup: day trade — {day.get('why')}; scalp — {sc.get('why')}."
    return _plain({
        "symbol": symbol, "supported": True, "source": SOURCE, "asOf": int(now), "price": q, "direction": direction,
        "summary": text, "session": day.get("session") or session_info(now),
        "profile": {k: day.get(k) for k in ("adr", "htf", "divergence", "atr_pips")} | {"csm": csm},
        "daytrade": {k: day.get(k) for k in ("setup", "why", "buy", "sell", "sweep", "vwap", "choch", "fvg", "rsi")},
        "scalp": {k: sc.get(k) for k in ("setup", "why", "gates")},
        "sizing": _sizing(symbol, best, spec, balance, risk_pct), "notes": notes,
        "rules": {"minScore": MIN_QUALITY, "grades": dict(GRADES), "adrBlock": ADR_BLOCK, "tp": [MIN_RR, TP2_RR],
                  "scalpTp": [1.8, 3.0], "scalpBe": 0.9, "newsBufferMin": NEWS_BUFFER_MIN},
    })


# ------------------------------------------------------------------ backtester (AI training)


@dataclass
class Trade:
    direction: int
    strategy: str
    index: int  # signal bar: filled at its close
    entry: float
    stop: float  # where it started
    tp1: float
    tp2: float
    one_r: float
    sl_pips: float
    reason: str
    status: str = "open"  # open | LOSS | BE | WIN_BE | WIN_HALF | WIN_FULL | TIMEOUT
    closed: int | None = None
    exit: float | None = None
    r: float | None = None  # rounded to 2 decimals, as the repository reports it
    pnl: float | None = None  # unrounded R: the repository's equity curve compounds this one
    be_index: int | None = None  # bar on which the stop moved to entry at +1R
    tp1_index: int | None = None
    level: float | None = None  # the swept Asian level (SESSION_TARGET)
    notes: dict = field(default_factory=dict)  # "stop": the stop after it moved (entry ± spread)

    @property
    def stop_now(self) -> float:
        return self.notes.get("stop", self.stop)


def _bt_adx(h, l, c, period: int = 14) -> np.ndarray:
    """The backtester's ADX: Wilder smoothing as an exponential mean from the first bar (pandas, as there)."""
    hi, lo, cl = pd.Series(h, dtype=float), pd.Series(l, dtype=float), pd.Series(c, dtype=float)
    up, down = hi.diff(), -lo.diff()
    plus_dm = np.where((up > down) & (up > 0), up, 0.0)
    minus_dm = np.where((down > up) & (down > 0), down, 0.0)
    tr = pd.concat([hi - lo, (hi - cl.shift(1)).abs(), (lo - cl.shift(1)).abs()], axis=1).max(axis=1)
    alpha = 1.0 / period
    atr = tr.ewm(alpha=alpha, adjust=False).mean()
    pdm = pd.Series(plus_dm).ewm(alpha=alpha, adjust=False).mean()
    mdm = pd.Series(minus_dm).ewm(alpha=alpha, adjust=False).mean()
    plus_di = 100.0 * (pdm / atr.replace(0, np.nan))
    minus_di = 100.0 * (mdm / atr.replace(0, np.nan))
    dx = 100.0 * (plus_di - minus_di).abs() / (plus_di + minus_di).replace(0, np.nan)
    return dx.ewm(alpha=alpha, adjust=False).mean().fillna(0).to_numpy()


def _h1_trend(m15: Bars, h1: Bars | None, causal: bool) -> np.ndarray:
    """H1 EMA9 vs EMA21 (+1 / −1) for each M15 bar; 0 before the first H1 bar. Causal: the newest H1 bar closed by the
    M15 bar's close; else (the repository) the H1 bar that opened at or before the M15 bar opened."""
    if h1 is None or len(h1) <= 20:
        return np.zeros(len(m15))
    trend = np.where(_ema(h1.close, 9) > _ema(h1.close, 21), 1.0, -1.0)
    if causal:
        j = np.searchsorted(h1.time + 3600, m15.time + 900, side="right") - 1
    else:
        j = np.searchsorted(h1.time, m15.time, side="right") - 1
    return np.where(j >= 0, trend[np.clip(j, 0, len(h1) - 1)], 0.0)


def _pivots(m15: Bars, d1: Bars | None) -> tuple[np.ndarray, np.ndarray]:
    """R1 / S1 of the previous daily bar for each M15 bar (NaN before the first): pivots of day D apply from D + 1."""
    n = len(m15)
    if d1 is None or len(d1) <= 5:
        return np.full(n, np.nan), np.full(n, np.nan)
    p = (d1.high + d1.low + d1.close) / 3.0
    r1, s1 = 2 * p - d1.low, 2 * p - d1.high
    j = np.searchsorted(d1.time + 86400, m15.time, side="right") - 1
    ok = j >= 0
    jj = np.clip(j, 0, len(d1) - 1)
    return np.where(ok, r1[jj], np.nan), np.where(ok, s1[jj], np.nan)


def _stopped(a: Trade, min_rr: float, exact: bool) -> tuple[float, str]:
    """Result when the stop is hit: after TP1 the half taken there (at break-even the rest adds 0; without the
    break-even move the rest loses 1R — the repository books 0.5 × min_rr either way); else break-even 0, or −1R."""
    if a.tp1_index is not None:
        if exact or "stop" in a.notes:
            return 0.5 * min_rr, "WIN_BE"
        return 0.5 * min_rr - 0.5, "WIN_HALF"
    return (0.0, "BE") if a.be_index is not None else (-1.0, "LOSS")


def manage(a: Trade, i: int, h, l, c, pip: float, min_rr: float = MIN_RR, breakeven: str = "1r",
           exact: bool = False, spread: float = SPREAD_PIPS) -> bool:
    """One bar of an open trade, in the repository's order: break-even at +1R ("1r"), the stop, TP1 (half closes; the
    stop moves to entry ± spread with "1r" and "tp1"), TP2, then the time limit (BT_TIMEOUT bars after the signal).
    Returns True when the trade closed on bar `i` (status, exit, r, pnl and closed are set)."""
    d = a.direction
    closed, pnl = False, 0.0
    hit = (lambda x: h[i] >= x) if d > 0 else (lambda x: l[i] <= x)  # price reached x in the trade's favour
    against = (lambda x: l[i] <= x) if d > 0 else (lambda x: h[i] >= x)
    be_price = a.entry + d * spread * pip
    if breakeven == "1r" and a.be_index is None and hit(a.one_r) and (exact or not against(a.stop_now)):
        a.notes["stop"], a.be_index = be_price, i  # (SHARX) not on a bar that also touched the stop in force
    stop_now = a.stop_now
    if against(stop_now):
        pnl, a.status = _stopped(a, min_rr, exact)
        closed, a.exit = True, stop_now
    elif a.tp1_index is None and hit(a.tp1):
        a.tp1_index = i
        if breakeven in ("1r", "tp1"):
            a.notes["stop"] = be_price
    elif hit(a.tp2):
        pnl, a.status, closed, a.exit = 0.5 * min_rr + 0.5 * (min_rr * 1.75), "WIN_FULL", True, a.tp2
    if not closed and i - a.index >= BT_TIMEOUT:
        close = float(c[i])
        pips = (close - a.entry) / pip if d > 0 else (a.entry - close) / pip
        rest = pips / a.sl_pips
        pnl = rest if (exact or a.tp1_index is None) else 0.5 * min_rr + 0.5 * rest
        closed, a.status, a.exit = True, "TIMEOUT", close
    if closed:
        a.r, a.pnl, a.closed = round(pnl, 2), pnl, i
    return closed


def backtest(symbol: str, m15: Bars, h1: Bars | None = None, d1: Bars | None = None, strategy: str = "MTF_TREND",
             min_rr: float = MIN_RR, require_killzone: bool = True, breakeven: str = "1r",
             exact: bool = False) -> list[Trade]:
    """The repository's backtester on M15 bars. Entry at the close of the signal bar (BUY pays the spread); per bar
    (see `manage`): break-even, the stop, TP1 = min_rr × R (half closes), TP2 = 1.75 × min_rr × R, and a close at
    market after 24 bars. One trade a day, only in the peak London (07:00–10:30 UTC) and New York (12:30–14:59)
    windows. `breakeven`: "1r" (the repository: stop to entry ± spread at +1R and at TP1), "tp1" (only at TP1 — the
    hybrid its research found best), "none" (stop never moves).

    `exact`: the repository as it is (H1 merge with the forming H1 bar, time-limit accounting, the loop ending 5 bars
    before the data and a trade still running dropped) — for the tests that compare both. Otherwise every bar up to
    the last is read and a trade still running is returned with status "open"."""
    if strategy not in BT_STRATEGIES:
        raise ValueError(f"strategi tidak dikenal: {strategy}")
    if breakeven not in BE_MODES:
        raise ValueError(f"mode break-even tidak dikenal: {breakeven}")
    pip, dg, spread = pip_size(symbol), digits(symbol), SPREAD_PIPS
    n = len(m15)
    if n < 150:
        return []
    h, l, c, t = m15.high, m15.low, m15.close, m15.time
    s = pd.Series(np.asarray(c, dtype=float))
    ema9, ema21 = _ema(c, 9), _ema(c, 21)
    ema200 = _ema(c, 200)
    zlema = (s + (s - s.shift(9))).ewm(span=20, adjust=False).mean().to_numpy()
    adx = _bt_adx(h, l, c, 14)
    atr = pd.Series(h - l, dtype=float).rolling(14).mean().bfill().to_numpy()
    h1_trend = _h1_trend(m15, h1, causal=not exact)
    r1, s1 = _pivots(m15, d1)
    with np.errstate(invalid="ignore"):
        bull = (ema9 > ema21) & (c > zlema) & (h1_trend >= 0)
        bear = (ema9 < ema21) & (c < zlema) & (h1_trend <= 0)
    raw = np.where(bull, 1, np.where(bear, -1, 0))
    persisted = np.zeros(n, dtype=int)
    for i in range(2, n):
        w = raw[i - 2:i + 1]
        persisted[i] = w[0] if (w[0] == w[1] == w[2] and w[0] != 0) else 0
    hour, minute, day = _hour(t), _minute(t), _day(t)
    trades: list[Trade] = []
    active: Trade | None = None
    last_day = None
    for i in range(50, n - 5 if exact else n):
        if active is not None:
            if manage(active, i, h, l, c, pip, min_rr, breakeven, exact, spread):
                trades.append(active)
                active = None
            continue
        if require_killzone:
            london = (7 <= hour[i] <= 9) or (hour[i] == 10 and minute[i] <= 30)
            new_york = (hour[i] == 12 and minute[i] >= 30) or (13 <= hour[i] <= 14)
            if not (london or new_york):
                continue
        if last_day == day[i]:
            continue
        direction, entry, stop, reason, level = 0, None, None, "", None
        if strategy == "MTF_TREND":
            if persisted[i] != 0 and persisted[i - 1] == 0:
                if adx[i] < 18.0 or (not exact and np.isnan(r1[i])):
                    continue  # weak trend; or (SHARX) the previous day's pivots are not known yet
                swing_low, swing_high = l[max(0, i - 8):i].min(), h[max(0, i - 8):i].max()
                close, atr_i = float(c[i]), float(atr[i])
                if persisted[i] == 1 and close > ema200[i]:
                    if not np.isnan(r1[i]) and close >= float(r1[i]) * 0.999:
                        continue
                    direction, entry = 1, close + spread * pip
                    stop = min(swing_low, entry - atr_i * 1.8)
                    reason = "Konsensus momentum MTF (M15 + H1) di atas EMA200"
                elif persisted[i] == -1 and close < ema200[i]:
                    if not np.isnan(s1[i]) and close <= float(s1[i]) * 1.001:
                        continue
                    direction, entry = -1, close
                    stop = max(swing_high, entry + atr_i * 1.8) + spread * pip
                    reason = "Konsensus momentum MTF (M15 + H1) di bawah EMA200"
        else:  # SESSION_TARGET
            asian = (day == day[i]) & (hour < 7)
            if asian.sum() >= 4:
                a_high, a_low = h[asian].max(), l[asian].min()
                a_range = (a_high - a_low) / pip
                if 12.0 <= a_range <= 45.0:
                    close, atr_i = float(c[i]), float(atr[i])
                    if l[i - 1] < a_low and close > a_low:
                        direction, entry, level = 1, close + spread * pip, a_low
                        stop = min(float(l[i - 1]), float(l[i])) - atr_i * 0.4
                        reason = f"Sweep low Asia {a_low:.5f}, kembali masuk range"
                    elif h[i - 1] > a_high and close < a_high:
                        direction, entry, level = -1, close, a_high
                        stop = max(float(h[i - 1]), float(h[i])) + atr_i * 0.4 + spread * pip
                        reason = f"Sweep high Asia {a_high:.5f}, kembali masuk range"
        if not direction:
            continue
        sl_pips = abs(entry - stop) / pip
        if not BT_SL_PIPS[0] <= sl_pips <= BT_SL_PIPS[1]:
            continue
        tp1_pips, tp2_pips = sl_pips * min_rr, sl_pips * (min_rr * 1.75)
        active = Trade(direction, strategy, i, round(entry, dg), round(stop, dg), round(entry + direction * tp1_pips * pip, dg),
                       round(entry + direction * tp2_pips * pip, dg), entry + direction * sl_pips * pip, round(sl_pips, 1),
                       reason, level=level)
        last_day = day[i]
    if active is not None and not exact:
        trades.append(active)  # still running on the last bar
    return trades


def resume(symbol: str, bars: Bars, a: Trade, min_rr: float = MIN_RR, breakeven: str = "1r") -> Trade:
    """Advance a stored trade (its signal bar `a.index` in `bars`) bar by bar from the bar after its fill, with the
    rules of the setting it was opened with — for journal rows the active setting no longer regenerates. A research
    strategy's trade runs on with its own rules (resume_research)."""
    if a.strategy in RESEARCH:
        return resume_research(symbol, bars, a)
    pip = pip_size(symbol)
    for i in range(a.index + 1, len(bars)):
        if manage(a, i, bars.high, bars.low, bars.close, pip, min_rr, breakeven):
            break
    return a


def summary(trades: list[Trade]) -> dict:
    """The repository's report on a 10 000 balance risking 1 % a trade: win rate (wins = R > 0), profit factor of the
    trades' cash results, expectancy, net return and drawdown of the compounded equity curve."""
    closed = [x for x in trades if x.r is not None]
    if not closed:
        return {"trades": 0, "winRate": 0.0, "profitFactor": 0.0}
    rs = np.array([x.r for x in closed])
    wins, losses, bes = int((rs > 0).sum()), int((rs < 0).sum()), int((rs == 0).sum())
    equity, curve, cash = 10000.0, [10000.0], []
    for x in closed:  # the equity compounds the unrounded R, each trade's cash is reported to the cent
        result = equity * (1.0 / 100.0) * x.pnl
        equity += result
        curve.append(round(equity, 2))
        cash.append(round(result, 2))
    cash_arr = np.array(cash)
    gain, loss = cash_arr[cash_arr > 0].sum(), abs(cash_arr[cash_arr < 0].sum())
    win_rate = round((wins / len(rs)) * 100.0, 1)
    avg_win = rs[rs > 0].mean() if wins else 0.0
    avg_loss = abs(rs[rs < 0].mean()) if losses else 0.0
    eq = pd.Series(curve)
    peak = eq.cummax()
    return {"trades": len(rs), "wins": wins, "losses": losses, "breakevens": bes, "winRate": win_rate,
            "profitFactor": float(round(gain / loss, 2) if loss > 0 else round(gain, 2)),
            "netPct": round(((equity - 10000.0) / 10000.0) * 100.0, 2),
            "expectancyR": float(round(((win_rate / 100.0) * avg_win) - (((100.0 - win_rate) / 100.0) * avg_loss), 2)),
            "maxDrawdownPct": float(round(abs(((eq - peak) / peak * 100.0).min()), 2))}


# ------------------------------------------------------------------ the repository's research strategies (test_*.py)
#
# Besides backtester.py, the repository backtests one strategy per research script, each on the same M15 bars
# (H1_FLOW on H1 bars, the scalper on M1 bars) with its own entry rule, windows, stop, targets, break-even and time
# limit. They are ported here as written there; `exact=True` reproduces each script (tools/institutional_diff.py runs
# them side by side). The scripts' docstrings promise more than their code does: test_trend_fvg.py describes strategies
# B and C but implements only A, backtester.py names a JUDAS_SWING strategy it never implements, the H1 engine and
# ULTIMATE describe a currency-strength filter they never apply, and backtest_today_scalper.py / compare_breakeven.py
# import a compute_adx that scalper_engine.py does not define (they stop at import; test_3_be_modes.py runs the same
# scalper simulation). Only the code is ported.
#
# SHARX corrections when not exact, as for the backtester: higher-timeframe filters (H1, M5, M15) from bars already
# closed; a bar that reaches the break-even or profit-lock level and also touches the stop in force counts as the stop;
# a close by the time limit after TP1 keeps the half taken at TP1; a stop hit after TP1 without the break-even move
# loses the remaining half; ULTIMATE's trailing stop moves only forward and only from the bar after the one whose
# close it is computed from; every bar up to the last is read and a trade still running is returned open.

RESEARCH = {  # name: (label, script)
    "TREND_FVG": ("TREND FVG", "test_trend_fvg.py"),
    "MTF_MOMENTUM": ("MTF MOMENTUM", "test_mtf_momentum.py"),
    "H1_FLOW": ("H1 FLOW", "test_h1_engine.py"),
    "SESSION_RANGE": ("SESSION RANGE", "test_session_target.py"),
    "ULTIMATE": ("ULTIMATE", "test_ultimate.py"),
    "OPTIMIZED": ("OPTIMIZED", "test_loss_fixes.py"),
    "SNIPER": ("SNIPER", "optimize_test.py"),
}
ALL_STRATEGIES = BT_STRATEGIES + tuple(RESEARCH)
_TP12 = {  # strategy: (TP1 R with half closed, TP2 R, time limit in its bars, break-even trigger R)
    "TREND_FVG": (2.0, 3.5, 20, 1.0),
    "MTF_MOMENTUM": (1.8, 3.2, 24, 1.0),
    "H1_FLOW": (2.0, 3.5, 48, 1.0),
    "OPTIMIZED": (2.0, 3.5, 28, 0.85),
    "SNIPER": (1.8, 3.5, 28, 1.0),
}
SESSION_RANGE_LIMIT = 28   # bars, or the 16:00 UTC session close
ULTIMATE_LIMIT, ULTIMATE_TP, ULTIMATE_LOCK = 36, 3.5, (0.8, 0.2)  # at +0.8R the stop goes to +0.2R, then trails EMA21
SCALP_BE_MODES = ("EARLY_BE", "TP1_THEN_BE", "NO_BE")  # test_3_be_modes.py: at +0.9R, only after TP1, never
SCALP_TP, SCALP_LIMIT, SCALP_COOLDOWN = (1.8, 3.0), 20, 5


def _rolling_range_atr(h, l, n: int = 14) -> np.ndarray:
    """The scripts' ATR: mean high − low of the last n bars, back-filled."""
    return (pd.Series(np.asarray(h, dtype=float)) - pd.Series(np.asarray(l, dtype=float))).rolling(n).mean().bfill().to_numpy()


def _rsi_ewm(c, period: int = 14) -> np.ndarray:
    """The scripts' RSI: gains and losses averaged with alpha 1/period (losses of 0 replaced by 1e-9)."""
    s = pd.Series(np.asarray(c, dtype=float))
    delta = s.diff()
    gain = delta.clip(lower=0).ewm(alpha=1 / period, adjust=False).mean()
    loss = (-delta.clip(upper=0)).ewm(alpha=1 / period, adjust=False).mean().replace(0, 1e-9)
    return (100 - (100 / (1 + (gain / loss)))).to_numpy()


def _persisted_mtf(c, ema9, ema21, h1_trend) -> np.ndarray:
    """The MTF consensus of the scripts (EMA9 vs EMA21, close vs ZLEMA20, H1 trend), held for 3 bars."""
    s = pd.Series(np.asarray(c, dtype=float))
    zlema = (s + (s - s.shift(9))).ewm(span=20, adjust=False).mean().to_numpy()
    with np.errstate(invalid="ignore"):
        bull = (ema9 > ema21) & (c > zlema) & (h1_trend >= 0)
        bear = (ema9 < ema21) & (c < zlema) & (h1_trend <= 0)
    raw = np.where(bull, 1, np.where(bear, -1, 0))
    out = np.zeros(len(raw), dtype=int)
    for i in range(2, len(raw)):
        w = raw[i - 2:i + 1]
        out[i] = w[0] if (w[0] == w[1] == w[2] and w[0] != 0) else 0
    return out


def manage_tp12(a: Trade, i: int, h, l, c, pip: float, tp1_r: float, tp2_r: float, limit: int, exact: bool = False,
                spread: float = SPREAD_PIPS, early_be: bool = True, be_at_tp1: bool = True,
                round_limit: bool = False) -> bool:
    """One bar of a trade under the research scripts' common management, in their order: stop to entry ± spread when
    price reaches `a.one_r` (early_be), the stop, TP1 (half closes; the stop moves to entry ± spread when be_at_tp1),
    TP2, then the close at market `limit` bars after the signal bar. Results in R as they book them: a stop after TP1
    0.5 × TP1, at break-even 0, else −1; TP2 0.5 × TP1 + 0.5 × TP2; the time limit (close − entry) / stop."""
    d = a.direction
    hit = (lambda x: h[i] >= x) if d > 0 else (lambda x: l[i] <= x)
    against = (lambda x: l[i] <= x) if d > 0 else (lambda x: h[i] >= x)
    be_price = a.entry + d * spread * pip
    closed, pnl = False, 0.0
    if early_be and a.be_index is None and hit(a.one_r) and (exact or not against(a.stop_now)):
        a.notes["stop"], a.be_index = be_price, i
    stop_now = a.stop_now
    if against(stop_now):
        if a.tp1_index is not None:
            pnl, a.status = (0.5 * tp1_r, "WIN_BE") if (exact or "stop" in a.notes) else (0.5 * tp1_r - 0.5, "WIN_HALF")
        elif a.be_index is not None:
            pnl, a.status = 0.0, "BE"
        else:
            pnl, a.status = -1.0, "LOSS"
        closed, a.exit = True, stop_now
    elif a.tp1_index is None and hit(a.tp1):
        a.tp1_index = i
        if be_at_tp1:
            a.notes["stop"] = be_price
    elif hit(a.tp2):
        pnl, a.status, closed, a.exit = 0.5 * tp1_r + 0.5 * tp2_r, "WIN_FULL", True, a.tp2
    if not closed and (i - a.index) >= limit:
        close = c[i]
        pips = (close - a.entry) / pip if d > 0 else (a.entry - close) / pip
        rest = pips / a.sl_pips
        if round_limit:
            rest = round(rest, 2)
        pnl = rest if (exact or a.tp1_index is None) else 0.5 * tp1_r + 0.5 * rest
        closed, a.status, a.exit = True, "TIMEOUT", close
    if closed:
        a.r, a.pnl, a.closed = round(pnl, 2), pnl, i
    return closed


def manage_session_range(a: Trade, i: int, h, l, c, t, pip: float, exact: bool = False, spread: float = SPREAD_PIPS) -> bool:
    """SESSION_RANGE: one target (the other side of the Asian range); stop to entry ± spread halfway to it; closed at
    market at 16:00 UTC or SESSION_RANGE_LIMIT bars after the signal bar."""
    d = a.direction
    hit = (lambda x: h[i] >= x) if d > 0 else (lambda x: l[i] <= x)
    against = (lambda x: l[i] <= x) if d > 0 else (lambda x: h[i] >= x)
    closed, pnl = False, 0.0
    if a.be_index is None and hit(a.notes["mid"]) and (exact or not against(a.stop_now)):
        a.notes["stop"], a.be_index = a.entry + d * spread * pip, i
    stop_now = a.stop_now
    if against(stop_now):
        pnl, a.status = (0.0, "BE") if a.be_index is not None else (-1.0, "LOSS")
        closed, a.exit = True, stop_now
    elif hit(a.tp2):
        pnl, a.status, closed, a.exit = a.notes["rr"], "WIN", True, a.tp2
    if not closed and (_hour(t[i]) >= 16 or (i - a.index) >= SESSION_RANGE_LIMIT):
        close = c[i]
        pips = (close - a.entry) / pip if d > 0 else (a.entry - close) / pip
        pnl, closed, a.status, a.exit = pips / a.sl_pips, True, "SESSION_CLOSE", close
    if closed:
        a.r, a.pnl, a.closed = round(pnl, 2), pnl, i
    return closed


def manage_ultimate(a: Trade, i: int, h, l, c, pip: float, ema21, atr, exact: bool = False) -> bool:
    """ULTIMATE: at +0.8R the stop goes to +0.2R, then trails EMA21 ∓ 0.3 ATR; one target at 3.5R; closed at market
    ULTIMATE_LIMIT bars after the signal bar. A stop exit books (stop − entry) / stop distance."""
    d = a.direction
    hit = (lambda x: h[i] >= x) if d > 0 else (lambda x: l[i] <= x)
    against = (lambda x: l[i] <= x) if d > 0 else (lambda x: h[i] >= x)
    lock_at, lock_to = ULTIMATE_LOCK
    closed, pnl = False, 0.0
    if exact:  # the script: lock and trail on this bar's own high and EMA21, then the stop on this same bar
        if a.be_index is None and hit(a.notes["lock"]):
            a.notes["stop"], a.be_index = a.entry + d * (a.sl_pips * lock_to * pip), i
        if a.be_index is not None and ((ema21[i] > a.stop_now) if d > 0 else (ema21[i] < a.stop_now)):
            a.notes["stop"] = ema21[i] - (atr[i] * 0.3) if d > 0 else ema21[i] + (atr[i] * 0.3)
    stop_now = a.stop_now
    if against(stop_now):
        pips = (stop_now - a.entry) / pip if d > 0 else (a.entry - stop_now) / pip
        pnl = pips / a.sl_pips
        closed, a.exit, a.status = True, stop_now, "PROFIT_TRAIL" if pnl > 0 else "LOSS"
    elif hit(a.tp2):
        pnl, closed, a.exit, a.status = ULTIMATE_TP, True, a.tp2, "TP_MAX"
    elif not exact:  # (SHARX) the lock and the trail count from the next bar, and the trail never loosens the stop
        if a.be_index is None and hit(a.notes["lock"]):
            a.notes["stop"], a.be_index = a.entry + d * (a.sl_pips * lock_to * pip), i
        if a.be_index is not None:
            trail = ema21[i] - (atr[i] * 0.3) if d > 0 else ema21[i] + (atr[i] * 0.3)
            if (trail > a.stop_now) if d > 0 else (trail < a.stop_now):
                a.notes["stop"] = trail
    if not closed and (i - a.index) >= ULTIMATE_LIMIT:
        close = c[i]
        pips = (close - a.entry) / pip if d > 0 else (a.entry - close) / pip
        pnl, closed, a.status, a.exit = pips / a.sl_pips, True, "TIMEOUT", close
    if closed:
        a.r, a.pnl, a.closed = round(pnl, 2), pnl, i
    return closed


def _new_trade(d, name, i, entry, stop, tp1_r, tp2_r, be_r, pip, reason, rounded=None, level=None, **notes) -> Trade:
    """A research trade opened at the close of bar i: TP1, TP2 and the break-even trigger as multiples of the stop
    distance, computed as the scripts compute them (rounded to `rounded` digits like OPTIMIZED when given)."""
    sl_pips = (entry - stop) / pip if d > 0 else (stop - entry) / pip
    tp1 = entry + d * (sl_pips * tp1_r * pip) if tp1_r is not None else None
    tp2 = entry + d * (sl_pips * tp2_r * pip)
    one_r = entry + d * (sl_pips * be_r * pip)
    if rounded is not None:
        entry, stop, tp1, tp2, one_r, sl_pips = (round(entry, rounded), round(stop, rounded), round(tp1, rounded),
                                                 round(tp2, rounded), round(one_r, rounded), round(sl_pips, 1))
    return Trade(d, name, i, entry, stop, tp1 if tp1 is not None else tp2, tp2, one_r, sl_pips, reason, level=level,
                 notes=dict(notes))


def _research_loop(n: int, start: int, tail_cut: int, exact: bool, manage, signal) -> list[Trade]:
    """The scripts' loop: a running trade is managed bar by bar (no new signal meanwhile); otherwise signal(i) may open
    one at the close of bar i. Exact: bars start..n − tail_cut − 1 and a trade still running at the end is dropped."""
    trades: list[Trade] = []
    active: Trade | None = None
    for i in range(start, n - tail_cut if exact else n):
        if active is not None:
            if manage(active, i):
                trades.append(active)
                active = None
            continue
        active = signal(i)
    if active is not None and not exact:
        trades.append(active)  # still running on the last bar
    return trades


def _trend_fvg(symbol: str, m15: Bars, exact: bool) -> list[Trade]:
    """test_trend_fvg.py, strategy A — trend continuation: EMA20 > EMA50 > EMA200 with the close above EMA50 (below for
    sells), a bar that dips to EMA20 and closes back above it; stop beyond the last 3 bars' low and EMA50 − 0.4 ATR
    (8–35 pips); London 07–10 and New York 12–15 UTC hours, one trade a day."""
    pip, spread, (tp1_r, tp2_r, limit, be_r) = pip_size(symbol), SPREAD_PIPS, _TP12["TREND_FVG"]
    n = len(m15)
    if n < 200:
        return []
    h, l, c, t = m15.high, m15.low, m15.close, m15.time
    ema20, ema50, ema200 = _ema(c, 20), _ema(c, 50), _ema(c, 200)
    atr = _rolling_range_atr(h, l)
    hour, day = _hour(t), _day(t)
    last_day = [None]

    def signal(i):
        if not ((7 <= hour[i] <= 10) or (12 <= hour[i] <= 15)) or last_day[0] == day[i]:
            return None
        bull = ema20[i] > ema50[i] > ema200[i] and c[i] > ema50[i]
        bear = ema20[i] < ema50[i] < ema200[i] and c[i] < ema50[i]
        a = None
        if bull and l[i] <= ema20[i] and c[i] > ema20[i]:
            entry = c[i] + (spread * pip)
            stop = min(l[i - 2:i + 1].min(), ema50[i]) - (atr[i] * 0.4)
            if 8.0 <= (entry - stop) / pip <= 35.0:
                a = _new_trade(1, "TREND_FVG", i, entry, stop, tp1_r, tp2_r, be_r, pip, "Tren naik (EMA20 > EMA50 > EMA200), pullback ke EMA20")
        elif bear and h[i] >= ema20[i] and c[i] < ema20[i]:
            entry = c[i]
            stop = max(h[i - 2:i + 1].max(), ema50[i]) + (atr[i] * 0.4) + (spread * pip)
            if 8.0 <= (stop - entry) / pip <= 35.0:
                a = _new_trade(-1, "TREND_FVG", i, entry, stop, tp1_r, tp2_r, be_r, pip, "Tren turun (EMA20 < EMA50 < EMA200), pullback ke EMA20")
        if a is not None:
            last_day[0] = day[i]
        return a
    return _research_loop(n, 30, 5, exact, lambda a, i: manage_tp12(a, i, h, l, c, pip, tp1_r, tp2_r, limit, exact, spread), signal)


def _mtf_momentum(symbol: str, m15: Bars, h1: Bars | None, d1: Bars | None, exact: bool) -> list[Trade]:
    """test_mtf_momentum.py — the MTF consensus (EMA9/21, ZLEMA20, H1 trend) held 3 bars, on its first bar; ADX ≥ 18;
    not into the previous day's R1 / S1; stop max(1.5 ATR, 12 pips) (10–45 pips); 07–16 UTC hours, one trade a day."""
    pip, spread, (tp1_r, tp2_r, limit, be_r) = pip_size(symbol), SPREAD_PIPS, _TP12["MTF_MOMENTUM"]
    n = len(m15)
    if n < 200:
        return []
    h, l, c, t = m15.high, m15.low, m15.close, m15.time
    ema9, ema21 = _ema(c, 9), _ema(c, 21)
    adx, atr = _bt_adx(h, l, c, 14), _rolling_range_atr(h, l)
    persisted = _persisted_mtf(c, ema9, ema21, _h1_trend(m15, h1, causal=not exact))
    r1, s1 = _pivots(m15, d1)
    hour, day = _hour(t), _day(t)
    last_day = [None]

    def signal(i):
        if not (7 <= hour[i] <= 16) or last_day[0] == day[i]:
            return None
        sig = persisted[i]
        if sig == 0 or persisted[i - 1] != 0 or adx[i] < 18.0:
            return None
        a = None
        if sig == 1:
            if not np.isnan(r1[i]) and c[i] >= r1[i] * 0.999:
                return None
            entry = c[i] + (spread * pip)
            stop = entry - max(atr[i] * 1.5, 12.0 * pip)
            if 10.0 <= (entry - stop) / pip <= 45.0:
                a = _new_trade(1, "MTF_MOMENTUM", i, entry, stop, tp1_r, tp2_r, be_r, pip, "Momentum MTF (M15 + H1) bertahan 3 candle, ADX ≥ 18")
        else:
            if not np.isnan(s1[i]) and c[i] <= s1[i] * 1.001:
                return None
            entry = c[i]
            stop = entry + max(atr[i] * 1.5, 12.0 * pip) + (spread * pip)
            if 10.0 <= (stop - entry) / pip <= 45.0:
                a = _new_trade(-1, "MTF_MOMENTUM", i, entry, stop, tp1_r, tp2_r, be_r, pip, "Momentum MTF (M15 + H1) bertahan 3 candle, ADX ≥ 18")
        if a is not None:
            last_day[0] = day[i]
        return a
    return _research_loop(n, 50, 5, exact, lambda a, i: manage_tp12(a, i, h, l, c, pip, tp1_r, tp2_r, limit, exact, spread), signal)


def h1_flow(symbol: str, h1: Bars, exact: bool = False) -> list[Trade]:
    """test_h1_engine.py on H1 bars (indices are H1 bars) — EMA20 > EMA50 > EMA200 with a pullback of the previous bar
    to EMA20 (within 0.2 %), the close back above EMA20 and RSI 45–68 (sells mirrored, RSI 32–55); stop beyond the
    previous bar and EMA50 ∓ 0.5 ATR (15–55 pips); London 07–10 and New York 12–15 UTC hours, no daily limit."""
    pip, spread, (tp1_r, tp2_r, limit, be_r) = pip_size(symbol), SPREAD_PIPS, _TP12["H1_FLOW"]
    n = len(h1)
    if n < 150:
        return []
    h, l, c, t = h1.high, h1.low, h1.close, h1.time
    ema20, ema50, ema200 = _ema(c, 20), _ema(c, 50), _ema(c, 200)
    atr, rsi = _rolling_range_atr(h, l), _rsi_ewm(c)
    hour = _hour(t)

    def signal(i):
        if not ((7 <= hour[i] <= 10) or (12 <= hour[i] <= 15)):
            return None
        bull = (c[i] > ema20[i] > ema50[i] > ema200[i]) and (l[i - 1] <= ema20[i] * 1.002) and (c[i] > ema20[i]) and (45 <= rsi[i] <= 68)
        bear = (c[i] < ema20[i] < ema50[i] < ema200[i]) and (h[i - 1] >= ema20[i] * 0.998) and (c[i] < ema20[i]) and (32 <= rsi[i] <= 55)
        if bull:
            entry = c[i] + (spread * pip)
            stop = min(l[i - 1], ema50[i]) - (atr[i] * 0.5)
            if 15.0 <= (entry - stop) / pip <= 55.0:
                return _new_trade(1, "H1_FLOW", i, entry, stop, tp1_r, tp2_r, be_r, pip, "Tren H1 naik, pullback ke EMA20, RSI 45–68")
        elif bear:
            entry = c[i]
            stop = max(h[i - 1], ema50[i]) + (atr[i] * 0.5) + (spread * pip)
            if 15.0 <= (stop - entry) / pip <= 55.0:
                return _new_trade(-1, "H1_FLOW", i, entry, stop, tp1_r, tp2_r, be_r, pip, "Tren H1 turun, pullback ke EMA20, RSI 32–55")
        return None
    return _research_loop(n, 50, 5, exact, lambda a, i: manage_tp12(a, i, h, l, c, pip, tp1_r, tp2_r, limit, exact, spread), signal)


def _asian_range(day, hour, h, l, i):
    asian = (day == day[i]) & (hour < 7)
    if asian.sum() < 4:
        return None
    return h[asian].max(), l[asian].min()


def _session_range(symbol: str, m15: Bars, exact: bool) -> list[Trade]:
    """test_session_target.py — the Asian range (00–07 UTC, 12–40 pips) swept by this or the previous bar and closed back
    inside with a candle in the trade's direction; stop beyond the sweep wick ∓ 0.3 ATR (≥ 6 pips); one target: the
    other side of the range ∓ 2 pips (≥ 1.5 × the stop); stop to entry halfway; 07:00–09:30 UTC, one trade a day."""
    pip, spread = pip_size(symbol), SPREAD_PIPS
    n = len(m15)
    if n < 200:
        return []
    o, h, l, c, t = m15.open, m15.high, m15.low, m15.close, m15.time
    atr = _rolling_range_atr(h, l)
    hour, minute, day = _hour(t), _minute(t), _day(t)
    last_day = [None]

    def signal(i):
        if not (7 <= hour[i] < 9 or (hour[i] == 9 and minute[i] <= 30)) or last_day[0] == day[i]:
            return None
        rng = _asian_range(day, hour, h, l, i)
        if rng is None:
            return None
        a_high, a_low = rng
        width = (a_high - a_low) / pip
        if width < 12.0 or width > 40.0:
            return None
        a = None
        if (l[i - 1] < a_low or l[i] < a_low) and c[i] > a_low and c[i] > o[i]:
            entry = c[i] + (spread * pip)
            stop = min(l[i - 1], l[i]) - (atr[i] * 0.3)
            sl_pips, tp = (entry - stop) / pip, a_high - (2.0 * pip)
            tp_pips = (tp - entry) / pip
            if sl_pips >= 6.0 and tp_pips >= sl_pips * 1.5:
                rr = round(tp_pips / sl_pips, 2)
                a = Trade(1, "SESSION_RANGE", i, entry, stop, tp, tp, entry + sl_pips * pip, sl_pips,
                          f"Sweep low Asia {a_low:.5f}, target high Asia", level=a_low,
                          notes={"mid": entry + (tp_pips * 0.5 * pip), "rr": rr})
        elif (h[i - 1] > a_high or h[i] > a_high) and c[i] < a_high and c[i] < o[i]:
            entry = c[i]
            stop = max(h[i - 1], h[i]) + (atr[i] * 0.3) + (spread * pip)
            sl_pips, tp = (stop - entry) / pip, a_low + (2.0 * pip)
            tp_pips = (entry - tp) / pip
            if sl_pips >= 6.0 and tp_pips >= sl_pips * 1.5:
                rr = round(tp_pips / sl_pips, 2)
                a = Trade(-1, "SESSION_RANGE", i, entry, stop, tp, tp, entry - sl_pips * pip, sl_pips,
                          f"Sweep high Asia {a_high:.5f}, target low Asia", level=a_high,
                          notes={"mid": entry - (tp_pips * 0.5 * pip), "rr": rr})
        if a is not None:
            last_day[0] = day[i]
        return a
    return _research_loop(n, 50, 5, exact, lambda a, i: manage_session_range(a, i, h, l, c, t, pip, exact, spread), signal)


def _ultimate(symbol: str, m15: Bars, exact: bool) -> list[Trade]:
    """test_ultimate.py — EMA9 > EMA21 > EMA50 > EMA200 with the close above EMA50, the previous bar touching EMA21 and
    the close back above EMA9 (sells mirrored); stop beyond the previous bar and EMA50 ∓ 0.4 ATR (8–35 pips); at +0.8R
    the stop locks +0.2R, then trails EMA21 ∓ 0.3 ATR; target 3.5R; 07–15 UTC hours, one trade a day."""
    pip, spread = pip_size(symbol), SPREAD_PIPS
    n = len(m15)
    if n < 200:
        return []
    h, l, c, t = m15.high, m15.low, m15.close, m15.time
    ema9, ema21, ema50, ema200 = _ema(c, 9), _ema(c, 21), _ema(c, 50), _ema(c, 200)
    atr = _rolling_range_atr(h, l)
    hour, day = _hour(t), _day(t)
    last_day = [None]

    def signal(i):
        if not (7 <= hour[i] <= 15) or last_day[0] == day[i]:
            return None
        bull = (ema9[i] > ema21[i] > ema50[i] > ema200[i]) and (c[i] > ema50[i])
        bear = (ema9[i] < ema21[i] < ema50[i] < ema200[i]) and (c[i] < ema50[i])
        a = None
        if bull and l[i - 1] <= ema21[i] and c[i] > ema9[i]:
            entry = c[i] + (spread * pip)
            stop = min(l[i - 1], ema50[i]) - (atr[i] * 0.4)
            sl_pips = (entry - stop) / pip
            if 8.0 <= sl_pips <= 35.0:
                a = _new_trade(1, "ULTIMATE", i, entry, stop, 1.8, ULTIMATE_TP, 1.0, pip, "EMA9 > EMA21 > EMA50 > EMA200, pullback ke EMA21",
                               lock=entry + (sl_pips * ULTIMATE_LOCK[0] * pip))
        elif bear and h[i - 1] >= ema21[i] and c[i] < ema9[i]:
            entry = c[i]
            stop = max(h[i - 1], ema50[i]) + (atr[i] * 0.4) + (spread * pip)
            sl_pips = (stop - entry) / pip
            if 8.0 <= sl_pips <= 35.0:
                a = _new_trade(-1, "ULTIMATE", i, entry, stop, 1.8, ULTIMATE_TP, 1.0, pip, "EMA9 < EMA21 < EMA50 < EMA200, pullback ke EMA21",
                               lock=entry - (sl_pips * ULTIMATE_LOCK[0] * pip))
        if a is not None:
            last_day[0] = day[i]
        return a
    return _research_loop(n, 50, 5, exact, lambda a, i: manage_ultimate(a, i, h, l, c, pip, ema21, atr, exact), signal)


def _optimized(symbol: str, m15: Bars, h1: Bars | None, exact: bool) -> list[Trade]:
    """test_loss_fixes.py — the MTF consensus held 3 bars, on its first bar; ADX ≥ 18; above EMA200 for buys (below for
    sells); stop at the 8-bar swing or 1.8 ATR, whichever is further (12–45 pips); break-even at +0.85R; prices rounded
    to the instrument's digits; London 07:00–10:30 and New York 12:30–14:59 UTC, one trade a day."""
    pip, dg, spread, (tp1_r, tp2_r, limit, be_r) = pip_size(symbol), digits(symbol), SPREAD_PIPS, _TP12["OPTIMIZED"]
    n = len(m15)
    if n < 150:
        return []
    h, l, c, t = m15.high, m15.low, m15.close, m15.time
    ema9, ema21, ema200 = _ema(c, 9), _ema(c, 21), _ema(c, 200)
    adx, atr = _bt_adx(h, l, c, 14), _rolling_range_atr(h, l)
    persisted = _persisted_mtf(c, ema9, ema21, _h1_trend(m15, h1, causal=not exact))
    hour, minute, day = _hour(t), _minute(t), _day(t)
    last_day = [None]

    def signal(i):
        london = (7 <= hour[i] <= 9) or (hour[i] == 10 and minute[i] <= 30)
        new_york = (hour[i] == 12 and minute[i] >= 30) or (13 <= hour[i] <= 14)
        if not (london or new_york) or last_day[0] == day[i]:
            return None
        sig = persisted[i]
        if sig == 0 or persisted[i - 1] != 0 or adx[i] < 18.0:
            return None
        swing_low, swing_high = l[max(0, i - 8):i].min(), h[max(0, i - 8):i].max()
        a = None
        if sig == 1 and c[i] > ema200[i]:
            entry = c[i] + (spread * pip)
            stop = min(swing_low, entry - (atr[i] * 1.8))
            if 12.0 <= (entry - stop) / pip <= 45.0:
                a = _new_trade(1, "OPTIMIZED", i, entry, stop, tp1_r, tp2_r, be_r, pip, "Konsensus MTF di atas EMA200, SL struktur", rounded=dg)
        elif sig == -1 and c[i] < ema200[i]:
            entry = c[i]
            stop = max(swing_high, entry + (atr[i] * 1.8)) + (spread * pip)
            if 12.0 <= (stop - entry) / pip <= 45.0:
                a = _new_trade(-1, "OPTIMIZED", i, entry, stop, tp1_r, tp2_r, be_r, pip, "Konsensus MTF di bawah EMA200, SL struktur", rounded=dg)
        if a is not None:
            last_day[0] = day[i]
        return a
    return _research_loop(n, 50, 5, exact, lambda a, i: manage_tp12(a, i, h, l, c, pip, tp1_r, tp2_r, limit, exact, spread,
                                                                    be_at_tp1=True, round_limit=True), signal)


def _sniper(symbol: str, m15: Bars, exact: bool) -> list[Trade]:
    """optimize_test.py — the Asian range (00–07 UTC, 10–50 pips) swept by this or the previous bar and rejected: the
    close back inside in the trade's direction with a wick of ≥ 30 % of the bar, near or beyond EMA200 (or RSI < 42 /
    > 58); stop beyond the sweep ∓ 0.5 ATR (8–40 pips); 07:00–09:30 and 12:00–14:30 UTC, one trade a day."""
    pip, spread, (tp1_r, tp2_r, limit, be_r) = pip_size(symbol), SPREAD_PIPS, _TP12["SNIPER"]
    n = len(m15)
    if n < 200:
        return []
    o, h, l, c, t = m15.open, m15.high, m15.low, m15.close, m15.time
    ema200, atr, rsi = _ema(c, 200), _rolling_range_atr(h, l), _rsi_ewm(c)
    hour, minute, day = _hour(t), _minute(t), _day(t)
    last_day = [None]

    def signal(i):
        london = (7 <= hour[i] < 9) or (hour[i] == 9 and minute[i] <= 30)
        new_york = (12 <= hour[i] < 14) or (hour[i] == 14 and minute[i] <= 30)
        if not (london or new_york) or last_day[0] == day[i]:
            return None
        rng = _asian_range(day, hour, h, l, i)
        if rng is None:
            return None
        a_high, a_low = rng
        width = (a_high - a_low) / pip
        if width < 10.0 or width > 50.0:
            return None
        span = h[i] - l[i]
        if span == 0:
            return None
        a = None
        swept_low = l[i - 1] < a_low or l[i] < a_low
        bull_reject = c[i] > a_low and c[i] > o[i]
        if swept_low and bull_reject and (min(o[i], c[i]) - l[i]) / span >= 0.30 and ((c[i] >= ema200[i] * 0.995) or (rsi[i] < 42.0)):
            entry = c[i] + (spread * pip)
            stop = min(l[i - 1], l[i]) - (atr[i] * 0.5)
            if 8.0 <= (entry - stop) / pip <= 40.0:
                a = _new_trade(1, "SNIPER", i, entry, stop, tp1_r, tp2_r, be_r, pip, f"Sweep low Asia {a_low:.5f} ditolak (wick ≥ 30 %)", level=a_low)
        swept_high = h[i - 1] > a_high or h[i] > a_high
        bear_reject = c[i] < a_high and c[i] < o[i]
        if a is None and swept_high and bear_reject and (h[i] - max(o[i], c[i])) / span >= 0.30 and ((c[i] <= ema200[i] * 1.005) or (rsi[i] > 58.0)):
            entry = c[i]
            stop = max(h[i - 1], h[i]) + (atr[i] * 0.5) + (spread * pip)
            if 8.0 <= (stop - entry) / pip <= 40.0:
                a = _new_trade(-1, "SNIPER", i, entry, stop, tp1_r, tp2_r, be_r, pip, f"Sweep high Asia {a_high:.5f} ditolak (wick ≥ 30 %)", level=a_high)
        if a is not None:
            last_day[0] = day[i]
        return a
    return _research_loop(n, 50, 10, exact, lambda a, i: manage_tp12(a, i, h, l, c, pip, tp1_r, tp2_r, limit, exact, spread), signal)


def scalp_backtest(symbol: str, m1: Bars, m5: Bars | None, m15: Bars | None, be_mode: str = "TP1_THEN_BE",
                   exact: bool = False) -> list[Trade]:
    """test_3_be_modes.py — the scalper simulated on M1 bars (indices are M1 bars): spread ≤ 16 % of the M5 ATR, M5 ADX
    (Wilder) ≥ 18 with the close beyond EMA9 beyond EMA21, an M1 body ≥ 0.9 × the 10-bar M1 range, the M15 EMA9/21
    trend on the same side, then an M1 sweep of the last 13 bars or a micro-CHoCH; stop 3–6 pips beyond the last two
    bars ∓ 0.3 M1 range, TP1 1.8R (half), TP2 3R, closed at market after 20 bars, 5 bars between scalps. `be_mode`:
    EARLY_BE (stop to entry ± spread at +0.9R and at TP1), TP1_THEN_BE (only at TP1, the research's best), NO_BE.
    Exact: only the last day of the M1 bars ("today" in the script); otherwise every day after the first."""
    if be_mode not in SCALP_BE_MODES:
        raise ValueError(f"mode break-even scalper tidak dikenal: {be_mode}")
    pip, dg, spread = pip_size(symbol), digits(symbol), SPREAD_PIPS
    if m5 is None or len(m5) < 50 or m1 is None or len(m1) < 100:
        return []
    n = len(m1)
    o, h, l, c, t = m1.open, m1.high, m1.low, m1.close, m1.time
    m5_ema9, m5_ema21 = _ema(m5.close, 9), _ema(m5.close, 21)
    m5_adx, m5_atr = wilder_adx(m5.high, m5.low, m5.close, 14), _rolling_range_atr(m5.high, m5.low)
    if exact:  # the M5 / M15 bar opened at or before the M1 bar opened (still forming)
        j5 = np.searchsorted(m5.time, t, side="right") - 1
    else:      # the newest M5 / M15 bar closed by the M1 bar's close
        j5 = np.searchsorted(m5.time + 300, t + 60, side="right") - 1
    ok5 = j5 >= 0
    jj5 = np.clip(j5, 0, len(m5) - 1)
    e9 = np.where(ok5, m5_ema9[jj5], np.nan)
    e21 = np.where(ok5, m5_ema21[jj5], np.nan)
    adx5 = np.where(ok5, m5_adx[jj5], np.nan)
    atr5 = np.where(ok5, m5_atr[jj5], np.nan)
    if m15 is not None and len(m15) >= 20:
        bull15 = _ema(m15.close, 9) >= _ema(m15.close, 21)
        j15 = (np.searchsorted(m15.time, t, side="right") if exact else np.searchsorted(m15.time + 900, t + 60, side="right")) - 1
        m15_bull = np.where(j15 >= 0, bull15[np.clip(j15, 0, len(m15) - 1)], True)
    else:
        m15_bull = np.ones(n, dtype=bool)
    m1_atr = _rolling_range_atr(h, l, 10)
    day = _day(t)
    if exact:
        indices = np.nonzero(day == day[-1])[0]
    else:
        indices = np.nonzero(day > day[0])[0]
    trades: list[Trade] = []
    active: Trade | None = None
    last_exit = -20
    early, at_tp1 = be_mode == "EARLY_BE", be_mode in ("EARLY_BE", "TP1_THEN_BE")
    tp1_r, tp2_r = SCALP_TP
    for idx in indices:
        if active is not None:
            if manage_tp12(active, idx, h, l, c, pip, tp1_r, tp2_r, SCALP_LIMIT, exact, spread, early_be=early,
                           be_at_tp1=at_tp1, round_limit=True):
                trades.append(active)
                active, last_exit = None, idx
            continue
        if idx - last_exit < SCALP_COOLDOWN or idx < 1:
            continue
        atr_p = atr5[idx] / pip
        if atr_p > 0 and (spread / atr_p) * 100 > 16.0:
            continue
        price = c[idx]
        if np.isnan(e9[idx]) or np.isnan(e21[idx]) or adx5[idx] < 18.0:
            continue
        bull, bear = price > e9[idx] > e21[idx], price < e9[idx] < e21[idx]
        if not (bull or bear):
            continue
        range1 = m1_atr[idx]
        if np.isnan(range1) or range1 <= 0 or abs(c[idx] - o[idx]) < range1 * 0.9:
            continue
        p = idx - 1
        recent_low, recent_high = l[max(0, idx - 14):idx - 1].min(), h[max(0, idx - 14):idx - 1].max()
        direction, setup = 0, ""
        if bull and m15_bull[idx]:
            if l[p] <= recent_low and price > recent_low:
                direction, setup = 1, "M1 Liquidity Sweep"
            elif price > h[p] and c[p] <= o[p]:
                direction, setup = 1, "M1 Micro-CHoCH"
        elif bear and not m15_bull[idx]:
            if h[p] >= recent_high and price < recent_high:
                direction, setup = -1, "M1 Liquidity Sweep"
            elif price < l[p] and c[p] >= o[p]:
                direction, setup = -1, "M1 Micro-CHoCH"
        if not direction:
            continue
        if direction > 0:
            entry = price + (spread * pip)
            raw = min(l[idx], l[p]) - (range1 * 0.3)
            sl_pips = max(3.0, min(6.0, round((entry - raw) / pip, 1)))
            stop, tp1, tp2 = (round(entry - (sl_pips * pip), dg), round(entry + (sl_pips * 1.8 * pip), dg),
                              round(entry + (sl_pips * 3.0 * pip), dg))
            one_r = entry + (sl_pips * 0.9 * pip)
        else:
            entry = price
            raw = max(h[idx], h[p]) + (range1 * 0.3) + (spread * pip)
            sl_pips = max(3.0, min(6.0, round((raw - entry) / pip, 1)))
            stop, tp1, tp2 = (round(entry + (sl_pips * pip), dg), round(entry - (sl_pips * 1.8 * pip), dg),
                              round(entry - (sl_pips * 3.0 * pip), dg))
            one_r = entry - (sl_pips * 0.9 * pip)
        active = Trade(direction, "SCALP_M1", int(idx), entry, stop, tp1, tp2, one_r, sl_pips, setup)
    if active is not None and not exact:
        trades.append(active)
    return trades


def research(symbol: str, m15: Bars, strategy: str, exact: bool = False, h1: Bars | None = None,
             d1: Bars | None = None) -> list[Trade]:
    """One of the repository's research strategies on M15 bars (indices are M15 bars). H1 and D1 default to the bars
    summed from these M15 bars (the repository reads its MetaTrader H1 / D1 bars); H1_FLOW runs on those H1 bars and
    its trades are placed on the M15 bar that closes each H1 bar."""
    if strategy not in RESEARCH:
        raise ValueError(f"strategi riset tidak dikenal: {strategy}")
    if strategy == "H1_FLOW":
        hb = h1 if h1 is not None else _complete_hours(m15)
        if hb is None:
            return []
        return [_to_m15(a, hb, m15) for a in h1_flow(symbol, hb, exact)]
    if strategy == "TREND_FVG":
        return _trend_fvg(symbol, m15, exact)
    if strategy == "MTF_MOMENTUM":
        return _mtf_momentum(symbol, m15, h1 if h1 is not None else hourly(m15), d1 if d1 is not None else daily(m15), exact)
    if strategy == "SESSION_RANGE":
        return _session_range(symbol, m15, exact)
    if strategy == "ULTIMATE":
        return _ultimate(symbol, m15, exact)
    if strategy == "OPTIMIZED":
        return _optimized(symbol, m15, h1 if h1 is not None else hourly(m15), exact)
    return _sniper(symbol, m15, exact)


def _complete_hours(m15: Bars) -> Bars | None:
    """H1 bars summed from M15 bars, without a last hour whose four quarters are not all closed yet."""
    hb = hourly(m15)
    if hb is not None and len(hb) and int(m15.time[-1]) % 3600 != 2700:
        hb = Bars(hb.time[:-1], hb.open[:-1], hb.high[:-1], hb.low[:-1], hb.close[:-1], hb.volume[:-1], hb.fetched_at)
    return hb


def _m15_of(hb: Bars, j: int | None, m15: Bars) -> int | None:
    """The M15 bar that closes H1 bar j (the last M15 bar before the next hour)."""
    if j is None:
        return None
    return int(np.searchsorted(m15.time, hb.time[j] + 3600, side="left")) - 1


def _to_m15(a: Trade, hb: Bars, m15: Bars) -> Trade:
    a.notes["h1"] = a.index
    a.index = _m15_of(hb, a.index, m15)
    a.closed, a.be_index, a.tp1_index = (_m15_of(hb, a.closed, m15), _m15_of(hb, a.be_index, m15),
                                         _m15_of(hb, a.tp1_index, m15))
    return a


def resume_research(symbol: str, bars: Bars, a: Trade) -> Trade:
    """Advance a stored research trade (its signal bar `a.index` in M15 `bars`) with its own strategy's rules."""
    pip = pip_size(symbol)
    h, l, c, t = bars.high, bars.low, bars.close, bars.time
    if a.strategy == "H1_FLOW":
        hb = _complete_hours(bars)
        if hb is None:
            return a
        j = int(np.searchsorted(hb.time, bars.time[a.index] - (bars.time[a.index] % 3600), side="left"))
        a.index = j
        tp1_r, tp2_r, limit, _ = _TP12["H1_FLOW"]
        for i in range(j + 1, len(hb)):
            if manage_tp12(a, i, hb.high, hb.low, hb.close, pip, tp1_r, tp2_r, limit):
                break
        return _to_m15(a, hb, bars)
    if a.strategy == "SESSION_RANGE":
        step = lambda i: manage_session_range(a, i, h, l, c, t, pip)  # noqa: E731
    elif a.strategy == "ULTIMATE":
        ema21, atr = _ema(c, 21), _rolling_range_atr(h, l)
        step = lambda i: manage_ultimate(a, i, h, l, c, pip, ema21, atr)  # noqa: E731
    else:
        tp1_r, tp2_r, limit, _ = _TP12[a.strategy]
        step = lambda i: manage_tp12(a, i, h, l, c, pip, tp1_r, tp2_r, limit, round_limit=a.strategy == "OPTIMIZED")  # noqa: E731
    for i in range(a.index + 1, len(bars)):
        if step(i):
            break
    return a
