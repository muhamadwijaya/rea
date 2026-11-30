"""STRATEGI AI (JARVIS): SHARX's own high-probability strategy for every market, evolved per asset and timeframe by
the AI training (training.py, method "ai") and kept only where it has proven a win rate of at least 80 % out of sample.

The idea, as a professional mean-reversion trader runs it: trade only with the trend, and only a pullback that has
stretched too far against it; take a small, frequently reached profit and give the trade room with a wider stop and a
time limit. Four setups (Params.trigger), all inside the trend of EMA200 with EMA50 sloping the same way, in normal
volatility (ATR below twice its 100-bar median):
- RSI2: RSI(2) below `trig` (above 100 − `trig` for a sell) — the Connors pullback;
- BAND: the bar pierced the Bollinger band (20, `trig` × σ) against the trend and closed back inside;
- EMA: the bar dipped through EMA20 and closed back on the trend side of it;
- SWEEP: the bar took the lowest low (highest high) of the last 20 bars and closed back above (below) it, with a
  rejection wick of at least half its range.
The order is a limit `pull` × ATR beyond the signal close (a better fill than chasing), valid for `expiry` bars; the
target is `tp_atr` × ATR and the stop `sl_atr` × ATR from the price actually paid; whatever is still open after `hold`
bars is closed at market.

Costs are part of every result: the price paid includes the spread / fees of the market (cost), so a target only
counts when price has moved the target plus the cost, and R is measured from the price paid. The win rate and the
expectancy shown are after these costs. This module only finds the setups (pure numpy, no I/O); training.py turns
them into trades, simulates, tunes and journals them."""

from __future__ import annotations

import numpy as np

from . import institutional

SETUPS = ("RSI2", "BAND", "EMA", "SWEEP")
GATE_WIN_RATE = 0.80   # win rate a setting must reach before its signals are traded, on two unseen parts:
GATE_LOW = 0.70        # the test part (never used to choose it) with a Wilson lower bound (z = 1) this high
GATE_MIN_TRADES = 10   # over at least this many trades, with a positive expectancy after costs,
GATE_VALID_TRADES = 5  # and the validation part it was chosen on (at least this many trades), the same way
LIVE_WINDOW = 20       # the live guard looks at the pair's last closed trades of its setting ...
LIVE_MIN_TRADES = 10   # ... and pauses the pair when this many or more are below GATE_WIN_RATE

LABELS = {"RSI2": "pullback RSI(2)", "BAND": "pantulan Bollinger Band", "EMA": "pullback ke EMA20",
          "SWEEP": "sapuan likuiditas"}

# round-trip trading cost as a share of price, by market (spread, commission, IDX broker fees and tax); forex and
# metals in pips / dollars (institutional.pip_size). Estimates of a retail account; real accounts differ.
_COST_SHARE = {"crypto": 0.0010, "us_stocks": 0.0004, "idx": 0.0035, "indices": 0.0003, "commodities": 0.0004}
_MAJORS = {"EURUSD", "GBPUSD", "USDJPY", "USDCHF", "AUDUSD", "USDCAD", "NZDUSD"}


def cost(symbol: str, market: str, price: float) -> float:
    """Round-trip cost of one trade in price units."""
    s = symbol.upper()
    if s == "XAUUSD":
        return 0.30
    if s == "XAGUSD":
        return 0.03
    if institutional.supported(s):  # forex: spread in pips
        return (1.0 if s in _MAJORS else 1.8) * institutional.pip_size(s)
    return float(price) * _COST_SHARE.get(market, 0.0005)


def _ema(x: np.ndarray, n: int) -> np.ndarray:
    out = np.empty(len(x), dtype=float)
    if not len(x):
        return out
    a = 2.0 / (n + 1)
    out[0] = x[0]
    for i in range(1, len(x)):
        out[i] = a * x[i] + (1 - a) * out[i - 1]
    return out


def _wilder(x: np.ndarray, n: int) -> np.ndarray:
    out = np.full(len(x), np.nan)
    if len(x) < n:
        return out
    out[n - 1] = np.nanmean(x[:n])
    for i in range(n, len(x)):
        out[i] = (out[i - 1] * (n - 1) + x[i]) / n
    return out


def atr(h: np.ndarray, l: np.ndarray, c: np.ndarray, n: int = 14) -> np.ndarray:
    prev = np.r_[c[0], c[:-1]]
    tr = np.maximum(h - l, np.maximum(np.abs(h - prev), np.abs(l - prev)))
    return _wilder(tr, n)


def rsi(c: np.ndarray, n: int = 2) -> np.ndarray:
    d = np.diff(c, prepend=c[0])
    up, down = _wilder(np.maximum(d, 0.0), n), _wilder(np.maximum(-d, 0.0), n)
    with np.errstate(divide="ignore", invalid="ignore"):
        rs = up / down
        out = 100.0 - 100.0 / (1.0 + rs)
    out[(down == 0) & (up > 0)] = 100.0
    out[(down == 0) & (up == 0)] = 50.0
    return out


def _rolling(x: np.ndarray, n: int, fn) -> np.ndarray:
    out = np.full(len(x), np.nan)
    if len(x) >= n:
        windows = np.lib.stride_tricks.sliding_window_view(x, n)
        out[n - 1:] = fn(windows, axis=1)
    return out


_CACHE: dict[tuple, dict] = {}


def indicators(o, h, l, c, trend_len: int = 200) -> dict:
    """The indicators of a bar series, computed once per series (the tuner tries many settings on the same bars)."""
    key = (len(c), float(c[0]), float(c[-1]), float(c[len(c) // 2]), float(np.sum(h)), trend_len)
    hit = _CACHE.get(key)
    if hit is not None:
        return hit
    a = atr(h, l, c, 14)
    e50 = _ema(c, 50)
    ind = {"atr": a, "trend": _ema(c, trend_len), "e50": e50, "e20": _ema(c, 20),
           "slope": np.r_[np.zeros(5), e50[5:] - e50[:-5]],
           "calm": a <= 2.0 * _rolling(np.nan_to_num(a, nan=0.0), 100, np.median),  # NaN (warm-up) compares False
           "rsi2": rsi(c, 2), "mid": _rolling(c, 20, np.mean), "sd": _rolling(c, 20, np.std),
           "low20": np.r_[np.nan, _rolling(l, 20, np.min)[:-1]], "high20": np.r_[np.nan, _rolling(h, 20, np.max)[:-1]]}
    if len(_CACHE) > 8:
        _CACHE.pop(next(iter(_CACHE)))
    _CACHE[key] = ind
    return ind


def setups(o, h, l, c, trigger: str, trig: float, pull: float, side: str = "both",
           trend_len: int = 200) -> list[tuple[int, int, float, float, str]]:
    """(bar, direction, limit price, ATR, reason) of every setup, causal (each from bars up to and including it)."""
    n = len(c)
    if n < trend_len + 30 or trigger not in SETUPS:
        return []
    ind = indicators(o, h, l, c, trend_len)
    a, e20, e50 = ind["atr"], ind["e20"], ind["e50"]
    with np.errstate(invalid="ignore"):
        up = (c > ind["trend"]) & (ind["slope"] > 0) & ind["calm"]
        down = (c < ind["trend"]) & (ind["slope"] < 0) & ind["calm"]
        if trigger == "RSI2":
            long_t, short_t = up & (ind["rsi2"] < trig), down & (ind["rsi2"] > 100 - trig)
            why = (f"tren naik (di atas EMA{trend_len}), RSI(2) di bawah {trig:g}",
                   f"tren turun (di bawah EMA{trend_len}), RSI(2) di atas {100 - trig:g}")
        elif trigger == "BAND":
            lower, upper = ind["mid"] - trig * ind["sd"], ind["mid"] + trig * ind["sd"]
            long_t, short_t = up & (l <= lower) & (c > lower), down & (h >= upper) & (c < upper)
            why = (f"tren naik, menembus Bollinger bawah ({trig:g}σ) lalu close kembali di dalam",
                   f"tren turun, menembus Bollinger atas ({trig:g}σ) lalu close kembali di dalam")
        elif trigger == "EMA":
            long_t = up & (e20 > e50) & (l <= e20) & (c > e20)
            short_t = down & (e20 < e50) & (h >= e20) & (c < e20)
            why = ("tren naik, harga turun menyentuh EMA20 lalu close di atasnya",
                   "tren turun, harga naik menyentuh EMA20 lalu close di bawahnya")
        else:  # SWEEP
            rng = np.maximum(h - l, 1e-12)
            long_t = up & (l < ind["low20"]) & (c > ind["low20"]) & ((c - l) >= 0.5 * rng)
            short_t = down & (h > ind["high20"]) & (c < ind["high20"]) & ((h - c) >= 0.5 * rng)
            why = ("tren naik, low 20 candle disapu lalu ditolak (sumbu bawah panjang)",
                   "tren turun, high 20 candle disapu lalu ditolak (sumbu atas panjang)")
    out = []
    for i in np.nonzero((long_t if side != "short" else False) | (short_t if side != "long" else False))[0]:
        i = int(i)
        if i < trend_len + 20 or not np.isfinite(a[i]) or a[i] <= 0:
            continue
        if long_t[i] and side in ("both", "long"):
            out.append((i, 1, float(c[i] - pull * a[i]), float(a[i]), why[0]))
        elif short_t[i] and side in ("both", "short"):
            out.append((i, -1, float(c[i] + pull * a[i]), float(a[i]), why[1]))
    return out


def gate(test: dict, validation: dict | None, low: float) -> bool:
    """Whether a setting passes the 80 % gate: on the test part (≥ GATE_MIN_TRADES trades, win rate ≥ 80 %, Wilson
    lower bound ≥ GATE_LOW, expectancy after costs > 0) and on the validation part (≥ GATE_VALID_TRADES trades, win rate
    ≥ 80 %, expectancy > 0). Measured on history kept back from tuning, the second condition is what separated the
    settings that held 80 % from those that did not."""
    n, w = test.get("trades") or 0, test.get("wins") or 0
    on_test = n >= GATE_MIN_TRADES and w / n >= GATE_WIN_RATE and low >= GATE_LOW and (test.get("expectancyR") or 0) > 0
    v = validation or {}
    vn, vw = v.get("trades") or 0, v.get("wins") or 0
    on_valid = vn >= GATE_VALID_TRADES and vw / vn >= GATE_WIN_RATE and (v.get("expectancyR") or 0) > 0
    return on_test and on_valid
