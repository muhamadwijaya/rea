"""SMC virtual trading ("AI training"): signal journal, paper trades, measured accuracy and self-tuning.

Strategy (causal — every decision uses only bars up to that moment), see default_params / signals:
  every BOS / CHoCH (swing and internal, read at protected levels in smc.detect_structure) is a buy or sell
  setup: limit entry in its area (the FVG of the leg that broke structure, else the leg's order block), stop on
  the ATR band beyond the area (area edge ∓ k × ATR), TP1 at the break's extreme, TP2 beyond it. Half closes at
  TP1 and the stop moves to entry. One position at a time per asset and timeframe.

Lifecycle of every signal (bar by bar, with timestamps):
  PENDING → OPEN when price trades into the entry, or CANCELLED when, before entry: the structure breaks the
  other way, price closes beyond the stop, another position is still running, or the signal expires (with a
  single target also when price reaches it first; with TP1/TP2, TP1 follows the leg's new extreme instead).
  OPEN → WIN (TP2, or TP1 then back to entry) / LOSS (the stop itself — a bar touching the stop and a target
  is counted as a loss). The rule has no time exit: a trade ends only at its stop or targets (settings of
  earlier versions closed at market after `hold` bars: TIMEOUT). The moved stop applies from the bar after TP1.
  Result in R (risk units).

Live journal: signals created after an asset/timeframe starts being tracked are stored (SQLite, in the app
data folder) with the moment the system first saw them, and advanced as new bars arrive; closed rows are
frozen.

Training data: long history (market_data.HISTORY — 10 years of daily bars, 730 days of hourly / 4-hour bars,
60 days of 15-minute bars, at most 6000) with the fresher analysis bars as its tail, so every asset has several
times more out-of-sample trades than the chart's own window. Evaluations made on other data are redone first.

Learning happens at two levels, and each asset uses the most specific setting that has been proven:
  * Group (market × timeframe): the histories of up to GROUP_MAX_PAIRS assets of one market are pooled and
    split by time into 60 % train / 20 % validation / 20 % test. The grid is ranked on train, the winner is
    chosen on validation, and the test part (which never took part in the choice) is what gets reported.
  * Asset: a parameter grid is backtested on the asset's own history; the best set on the first 70 % is
    checked on the last 30 % (out of sample). It replaces the active set only when its out-of-sample win
    rate (Wilson lower bound) is higher and its expectancy stays positive, with a minimum number of trades —
    so the win rate cannot be bought with tiny targets (RR ≥ 1) or by fitting noise. An asset override is
    dropped again when the group setting does better on that asset.
  Inheritance: asset override → group setting → default. Every upgrade is versioned and logged.

Precision modes (normal / ketat / sangat ketat) raise that bar: only settings whose proven lower bound reaches
the mode's threshold count. The lower bound is stamped on every live signal when it appears, so live results
per mode are never chosen after the outcome is known.

Qualification: a signal counts as an AI trade only when the setting behind it has evidence — enough
out-of-sample trades, a Wilson lower bound of the win rate ≥ QUALIFY_LOW and a positive expectancy. Other
signals are still traded virtually as shadow trades (to keep learning) but are reported separately, so
adding many unproven assets cannot silently dilute — or inflate — the headline numbers. The goal shown is
99 %, but only measured results are reported.
"""

from __future__ import annotations

import bisect
import hashlib
import itertools
import json
import logging
import math
import sqlite3
import threading
import time
import types
from dataclasses import asdict, dataclass, field, replace
from datetime import datetime
from zoneinfo import ZoneInfo

import numpy as np

from . import ai_strategy, candles, fundamental, indicators, institutional, instruments, market_data, newsctx, paths, patterns, smc, strategy
from .errors import EngineError
from .market_data import Bars

log = logging.getLogger("smc.training")

TARGET_WIN_RATE = 0.70  # first milestone shown in the UI
GOAL_WIN_RATE = 0.99
SPLIT = 0.70
MIN_IS_TRADES = 8
MIN_OOS_TRADES = 5
ADOPT_Z = 1.64  # adoption compares one-sided 90 % lower bounds of the win rate
MIN_IMPROVEMENT = 0.02
MIN_RR = 1.0  # settings with a reward filter (Params.min_rr) skip setups paying less than they risk
CORE_TFS = ("5m", "15m", "1h", "4h", "1d", "1w")  # trained per asset, each with its own setting and evidence
TF_ORDER = ("1m", "5m", "15m", "1h", "4h", "1d", "1w")
# Bars the background tuner learns from per timeframe; the training lab can ask for up to MAX_TRAIN_BARS.
DEFAULT_TRAIN_BARS = {"5m": 6000, "15m": 5000, "1h": 6000, "4h": 3000, "1d": 2600, "1w": 1000}
MAX_TRAIN_BARS = market_data.HISTORY_MAX_BARS
MTF_ALIGNED = 0.5  # higher-timeframe alignment (−1…+1, relative to the trade) from which a trade counts as aligned
UNIVERSE_TFS = ("1d",)
TUNE_EVERY = 6 * 3600
HISTORY_BASIS = 6  # older evaluations are re-done first: short history (1), area rule (2, 3), latest-pivot CHoCH (4),
# leg-origin stop with a time exit (5)
INSTITUTIONAL_BASIS = 7  # the new strategy's: its search covers every strategy of the repository (7)


def basis_of(method: str) -> int:
    """The evaluation basis of a strategy: an evaluation made on another one is re-done first."""
    return INSTITUTIONAL_BASIS if method == "institutional" else HISTORY_BASIS
PREFETCH = 40  # long histories downloaded together for the next pairs due
RETRY_AFTER = 30 * 60  # a group or pair whose tuning failed waits this long before the next attempt
TF_SECONDS = {"1m": 60, "5m": 300, "10m": 600, "15m": 900, "1h": 3600, "4h": 14400, "1d": 86400, "1w": 604800}
CLOSED = ("win", "loss", "be", "timeout")
MIN_BARS = {"smc": 50, "institutional": 150, "ai": 260}  # bars a strategy needs (the AI setups: EMA200 and its warm-up)  # a finished trade (wins = R > 0; "be" = stopped at break-even, 0 R)
# Strategies with their own learned settings, journal and evidence (strategy.py chooses which one a pair uses):
# "smc" = the SMC rule below, "institutional" = the backtester of karidasd/forex-institutional-scalper (institutional.py),
# "ai" = STRATEGI AI, SHARX's own high-probability setups behind an 80 % gate (ai_strategy.py).
METHODS = ("smc", "institutional", "ai")
DB_FILES = {"smc": "training.db", "institutional": "training-institutional.db", "ai": "training-ai.db"}


@dataclass(frozen=True)
class Params:
    swing: int
    internal: int
    scope: str = "internal"  # which breaks create signals
    kinds: str = "all"  # "all" = BOS + CHoCH, "CHoCH" = only changes of character
    entry: str = "mid"  # "mid" | "edge" of the order block
    sl_atr: float = 0.3
    target: str = "liq"  # "liq" = the impulse extreme the break created (resting liquidity), "rr" = fixed RR
    rr: float = 1.5  # fixed reward:risk when target == "rr"
    pd_filter: bool = False
    trend_filter: bool = True
    expiry: int = 30  # bars a pending signal stays valid
    hold: int = 60  # bars an open trade may run before it is closed at market; 0 = no time exit (the rule)
    confluence: str = "none"  # extra SMC confirmation: "none" | "sweep" | "fvg" | "both"
    manage: str = "none"  # "none" | "partial" = close half at +1R and move the stop to entry
    mtf: str = "none"  # "none" | "align" = only trades the two higher timeframes' swing trends agree with
    # Field defaults keep the meaning of settings saved by earlier versions (order-block entry, one target);
    # default_params() starts new learning from the FVG rule below.
    zone: str = "ob"  # entry zone: "ob" = order block of the leg, "fvg" = the fair value gap inside the leg that broke
    ext: float = 0.618  # target "tp12": TP2 = TP1 + ext × the leg that broke structure
    min_rr: float = MIN_RR  # reward filter: setups paying less (TP1/TP2 blended) are not traded; 0 = every break
    method: str = "smc"  # "smc" (BOS / CHoCH areas) | "pattern" (chart patterns: `swing` = pivot length, `entry` =
    # "retest" = limit on the broken line or "close" of the breakout bar, `sl_atr` = the breakout candle's ATR band)
    take: str = "both"  # targets used: "both" (half at TP1, stop to entry, rest at TP2) | "tp1" | "tp2" (all there)
    zz: float = 2.0  # chart patterns: the ATR zigzag's turn (× ATR) that makes a swing point — the pattern size
    # method "institutional" (STRATEGI BARU): the repository's backtester — `min_rr` = its MIN_RR_RATIO (TP1 at
    # min_rr × R, TP2 at 1.75 × min_rr × R), `hold` = its 24-bar time limit
    strategy: str = "MTF_TREND"  # MTF_TREND | SESSION_TARGET
    breakeven: str = "1r"  # stop to entry ± spread at +1R and TP1 ("1r"), only at TP1 ("tp1"), never ("none")
    killzone: bool = True  # only in the peak London (07:00–10:30 UTC) and New York (12:30–15:00 UTC) windows
    # method "ai" (STRATEGI AI, ai_strategy.py): the setup, its threshold (RSI level or Bollinger σ), the target and
    # the limit's pull-back in ATR (`sl_atr` = the stop, `hold` = the time limit, `expiry` = the limit's life), the
    # sides traded and the trend's EMA
    trigger: str = "RSI2"
    trig: float = 10.0
    tp_atr: float = 0.6
    pull: float = 0.2
    side: str = "both"
    trend_len: int = 200

    def key(self) -> str:
        return json.dumps(asdict(self), sort_keys=True)

    @property
    def follows_rule(self) -> bool:
        """The SMC rule: every BOS / CHoCH of both scales traded from its FVG area with TP1 at the break's extreme and
        TP2 beyond. Settings of earlier versions skipped breaks (filters, one scale, minimum reward) or used other
        targets; they are no longer used. The institutional method follows the repository's backtester."""
        if self.method == "institutional":
            return self.strategy in institutional.ALL_STRATEGIES and self.breakeven in institutional.BE_MODES
        if self.method == "ai":
            return self.trigger in ai_strategy.SETUPS and self.side in ("both", "long", "short")
        return (self.scope == "both" and self.kinds == "all" and self.zone == "fvg" and self.target == "tp12"
                and self.min_rr <= 0 and not self.pd_filter and not self.trend_filter and self.confluence == "none"
                and self.mtf == "none" and self.hold <= 0)


def default_params(tf_key: str) -> Params:
    """Where learning starts — the SMC rule: every BOS / CHoCH (swing and internal) is a buy (bullish break) or sell
    (bearish) setup, none skipped: entry at the FVG inside the leg that broke structure (its order block when the leg
    has no open FVG), stop on the ATR band beyond the area (area low − 3 × ATR for a buy, area high + 3 × ATR for a
    sell — measured on 57 core assets × 15m–1d: 3 × ATR had the best expectancy of 1–3.5 ×), TP1 at that leg's
    extreme (the BOS / CHoCH high or low), TP2 beyond it; half closes at TP1 and the stop moves to entry; no time
    exit. The tuner only tunes how (pivot lengths, entry in the area, ATR band multiple, TP2, expiry)."""
    tf = market_data.timeframe(tf_key)
    return Params(swing=tf.swing, internal=tf.internal, scope="both", zone="fvg", target="tp12", trend_filter=False,
                  min_rr=0.0, sl_atr=3.0, hold=0)



def pattern_params(tf_key: str) -> Params:
    """Chart-pattern mode: pivots between the internal and the swing length; after the breakout, wait for the retest
    of the broken line (limit entry there); stop on the ATR band of the breakout candle (its low − k × ATR for a buy,
    its high + k × ATR for a sell); TP1 = Bulkowski's share of the height, TP2 = the full measured move; no time
    exit."""
    tf = market_data.timeframe(tf_key)
    return Params(swing=max(3, (tf.swing + tf.internal) // 2), internal=tf.internal, method="pattern", entry="retest",
                  sl_atr=PATTERN_SL_ATR, target="tp12", hold=0, trend_filter=False, min_rr=0.0, scope="both", zone="fvg",
                  zz=PATTERN_ZZ)


def institutional_params(tf_key: str = strategy.INSTITUTIONAL_TF) -> Params:
    """Where the new strategy starts: the repository's backtester as it runs there — MTF_TREND, break-even at +1R,
    half closed at TP1 = 2R, the rest at TP2 = 3.5R, the peak London / New York windows, closed at market after 24
    bars. Entry at the close of the signal bar (no pending order)."""
    return Params(swing=0, internal=0, method="institutional", scope="institutional", entry="close", target="tp12",
                  trend_filter=False, min_rr=institutional.MIN_RR, expiry=0, hold=institutional.BT_TIMEOUT,
                  strategy="MTF_TREND", breakeven="1r", killzone=True)


AI_HOLD = {"1m": 30, "5m": 36, "15m": 32, "1h": 24, "4h": 18, "1d": 10, "1w": 6}  # bars before a trade closes at market


def ai_params(tf_key: str = "1h") -> Params:
    """Where STRATEGI AI starts on a timeframe: the RSI(2) pullback in the trend, a buy (sell) limit 0.2 × ATR below
    (above) the signal close valid for 3 bars, target 0.6 × ATR and stop 2.5 × ATR from the price paid, closed at
    market after AI_HOLD bars. Every setting is then evolved per asset and timeframe by the tuner."""
    return Params(swing=0, internal=0, method="ai", scope="ai", entry="limit", target="atr", trend_filter=False,
                  min_rr=0.0, sl_atr=2.5, expiry=3, hold=AI_HOLD.get(tf_key, 24), trigger="RSI2", trig=10.0, tp_atr=0.6,
                  pull=0.2, side="both", trend_len=200)


def default_for(method: str, tf_key: str) -> Params:
    if method == "ai":
        return ai_params(tf_key)
    return institutional_params(tf_key) if method == "institutional" else default_params(tf_key)


def store_of(p: Params) -> str:
    """The strategy (METHODS) whose records a setting belongs to; chart patterns belong to the SMC mode."""
    return p.method if p.method in ("institutional", "ai") else "smc"


# ATR band of the breakout candle: measured on 57 core assets × 15m–1d with retest entries, 2 × ATR had the best
# expectancy of 1–3 × (1.5 × ATR, the usual "ATR stop loss" multiple, came second)
PATTERN_SL_ATR = 2.0
PATTERN_ZZ = 2.0  # swing points of the patterns: a turn of 2 × ATR (patterns.zigzag)


@dataclass
class Signal:
    direction: int
    kind: str
    scope: str
    created: int  # bar index of the break
    entry: float
    stop: float
    target: float
    status: str = "pending"  # pending | open | win | loss | timeout | cancelled
    manage: str = "none"
    opened: int | None = None
    closed: int | None = None
    exit: float | None = None
    r: float | None = None
    reason: str = ""
    align: float | None = None  # higher-timeframe alignment with this trade at its signal bar (−1…+1)
    tp1: float | None = None  # first target (target "tp12"): half closes here, then the stop moves to entry
    level: float | None = None  # the broken structure level and the pivot it came from (for the chart)
    pivot: int | None = None
    origin: float | None = None  # target "tp12": start of the leg; while pending, TP1 follows the leg's new extreme
    ext: float | None = None  # and TP2 stays `ext` × the leg beyond TP1
    tp1_hit: int | None = None  # bar on which TP1 was reached (the stop sits at entry from the next bar)
    fill: str = "limit"  # "limit" = waits for price to trade into `entry`; "close" = filled at the close of `created`
    take: str = "both"  # Params.take
    entry_slope: float = 0.0  # a limit that follows a sloped line: entry_line0 + slope × (bars since the signal)
    entry_line0: float = 0.0
    pattern: dict | None = None  # chart-pattern mode: its shape, height and measure-rule share (bar indices)
    zone_top: float | None = None  # the buy / sell area (FVG or order block) the entry sits in
    zone_bottom: float | None = None
    ict: dict = field(default_factory=dict)  # ICT checklist of the setup at its break (see ict_checks)
    be_hit: int | None = None  # bar on which the stop moved to break-even before TP1 (institutional +1R)
    inst: dict | None = None  # institutional trade: its own facts (1R level, SL pips, setting, break-even price)


# ------------------------------------------------------------------ bars


def _with_tail(long: Bars, short: Bars | None, cap: int = MAX_TRAIN_BARS) -> Bars:
    """Long history with the fresher bars of the analysis cache in place of its end (same timeframe grid)."""
    if short is None or not len(short) or not len(long) or short.time[-1] <= long.time[-1]:
        return long
    cut = int(np.searchsorted(long.time, short.time[0]))
    start = max(0, cut + len(short) - cap)
    join = lambda a, b: np.concatenate([a[:cut], b])[start:]  # noqa: E731
    return Bars(join(long.time, short.time), join(long.open, short.open), join(long.high, short.high),
                join(long.low, short.low), join(long.close, short.close), join(long.volume, short.volume), short.fetched_at)


def _last(b: Bars | None, n: int) -> Bars | None:
    if b is None or len(b) <= n:
        return b
    return Bars(b.time[-n:], b.open[-n:], b.high[-n:], b.low[-n:], b.close[-n:], b.volume[-n:], b.fetched_at)


def history(inst: instruments.Instrument, tf: str, bars: int | None = None) -> Bars | None:
    """Bars the tuner learns from: the last `bars` (default DEFAULT_TRAIN_BARS) of the long history with a fresh tail,
    else the analysis bars."""
    got = market_data.history_many([inst], tf).get(inst.symbol)
    short = market_data.cached(inst, tf)
    full = _with_tail(got, short) if isinstance(got, Bars) else short
    return _last(full, bars or DEFAULT_TRAIN_BARS.get(tf, 6000))


def higher_tfs(tf: str) -> list[str]:
    """The two trained timeframes above `tf` (5m → 15m, 1h; 4h → 1d, 1w; 1w → none)."""
    if tf not in TF_ORDER:
        return []
    i = TF_ORDER.index(tf)
    return [t for t in TF_ORDER[i + 1:] if t in CORE_TFS][:2]


def htf_alignment(inst: instruments.Instrument, tf: str, bars: Bars, download: bool = False) -> np.ndarray | None:
    """Per bar of `bars`: the swing trend of the two higher timeframes as known when that bar closed (only higher
    bars already closed by then — no hindsight), weighted 0.6 / 0.4, from −1 (both bearish) to +1 (both bullish).
    None when no higher-timeframe bars are at hand (without `download`, only bars already held are used)."""
    close_t = bars.time + TF_SECONDS.get(tf, 3600)
    parts, weights = [], []
    for weight, htf in zip((0.6, 0.4), higher_tfs(tf)):
        hb = None
        if download or market_data.history_cached(inst, htf):
            got = market_data.history_many([inst], htf).get(inst.symbol)
            hb = got if isinstance(got, Bars) else None
        if hb is None:
            hb = market_data.cached(inst, htf)
        if hb is None or len(hb) < 60:
            continue
        d = default_params(htf)
        trend = smc.analyze(hb.open, hb.high, hb.low, hb.close, d.swing, d.internal).swing.trend_history
        j = np.searchsorted(hb.time + TF_SECONDS.get(htf, 86400), close_t, side="right") - 1
        parts.append(weight * np.where(j >= 0, trend[np.clip(j, 0, len(hb) - 1)], 0).astype(float))
        weights.append(weight)
    if not parts:
        return None
    return np.sum(parts, axis=0) / sum(weights)


# ------------------------------------------------------------------ strategy + simulation


def _swing_range_at(r: smc.SmcResult):
    """Causal dealing range: last confirmed swing high / low at every bar."""
    n = len(r.atr)
    hi = np.full(n, np.nan)
    lo = np.full(n, np.nan)
    for p in sorted(r.swing.pivots, key=lambda p: p.confirmed):
        if p.confirmed >= n:
            continue
        (hi if p.kind == "high" else lo)[p.confirmed:] = p.price
    return hi, lo


def simulate(bars: Bars, s: Signal, against: set[int], expiry: int, hold: int) -> Signal:
    """Advance one signal through the bars after its creation (see module docstring)."""
    h, l, c = bars.high, bars.low, bars.close
    n = len(c)
    d = s.direction
    risk = abs(s.entry - s.stop)
    if s.fill == "close":  # filled at the close of the signal bar: stop and targets count from the next bar
        s.status, s.opened = "open", s.created
        end = n if hold <= 0 else min(n, s.opened + 1 + hold)
        return advance(bars, s, s.opened + 1, end)
    k = s.created + 1
    end_pending = min(n, s.created + 1 + expiry)
    first = s.tp1 if s.tp1 is not None and s.take != "tp2" else s.target  # the first target this trade uses
    while s.status == "pending" and k < end_pending:
        if k in against:
            s.status, s.closed, s.reason = "cancelled", k, "struktur berbalik sebelum entry"
            break
        if s.entry_slope:  # the retest meets a sloped line where it is on this bar
            limit = s.entry_line0 + s.entry_slope * (k - s.created)
            if (limit - s.stop) * d <= 0:
                s.status, s.closed, s.reason = "cancelled", k, "garis retest melewati stop"
                break
            s.entry = float(limit)
        touched = l[k] <= s.entry if d > 0 else h[k] >= s.entry
        if touched:
            s.status, s.opened = "open", k
            break
        if s.ext is not None:  # the BOS / CHoCH leg is still running: its new high (low) becomes TP1
            peak = h[k] if d > 0 else l[k]
            if (peak - s.tp1) * d > 0:
                s.tp1 = float(peak)
                s.target = float(peak + d * s.ext * abs(peak - s.origin))
        elif (h[k] >= first) if d > 0 else (l[k] <= first):
            s.status, s.closed, s.reason = "cancelled", k, "target tercapai sebelum entry"
            break
        if (c[k] < s.stop) if d > 0 else (c[k] > s.stop):
            s.status, s.closed, s.reason = "cancelled", k, "zona ditembus sebelum entry"
            break
        k += 1
    if s.status == "pending" and k >= s.created + 1 + expiry and n > s.created + expiry:
        s.status, s.closed, s.reason = "cancelled", s.created + expiry, "kedaluwarsa tanpa entry"
    if s.status != "open":
        return s
    end = n if hold <= 0 else min(n, s.opened + 1 + hold)
    advance(bars, s, s.opened, end)
    if s.status == "open" and hold > 0 and n > s.opened + hold:
        k = s.opened + hold
        risk = abs(s.entry - s.stop)
        rest = float((c[k] - s.entry) * d / risk)  # plain floats: results are serialised as JSON
        half = abs(_first_target(s) - s.entry) / risk
        s.status, s.closed, s.exit = "timeout", k, float(c[k])
        s.r, s.reason = round(0.5 * half + 0.5 * rest if s.tp1_hit is not None else rest, 3), "batas waktu, ditutup di harga pasar"
    return s


def _first_target(s: Signal) -> float:
    """Where half the position closes: TP1, else +1R ("partial")."""
    return s.tp1 if s.tp1 is not None else s.entry + s.direction * abs(s.entry - s.stop)


def _first(mask: np.ndarray) -> int | None:
    i = int(np.argmax(mask)) if len(mask) else 0
    return i if len(mask) and mask[i] else None


def advance(bars: Bars, s: Signal, start: int, end: int) -> Signal:
    """Run an open trade over bars [start, end): until TP1 the stop is the original one (the end of the red zone);
    a bar that touches the stop and a target counts as the stop. With `s.take` "both", half closes at TP1 and the
    stop sits at entry from the next bar, the rest runs to TP2; "tp1" closes everything at TP1; "tp2" everything at
    TP2 (the stop stays). Targets count from the bar after the fill (start == s.opened); a trade resumed later (live
    journal) counts them from `start`. Vectorised: an open trade has no time limit with the rule."""
    h, l = bars.high, bars.low
    d = s.direction
    risk = abs(s.entry - s.stop)
    level = _first_target(s)
    only_tp1 = s.take == "tp1" and s.tp1 is not None
    target = s.tp1 if only_tp1 else s.target
    reward = abs(target - s.entry) / risk
    partial = s.take == "both" and (s.tp1 is not None or (s.manage == "partial" and reward > 1.0 + 1e-9))
    half = abs(level - s.entry) / risk
    tp_name = "TP1" if s.tp1 is not None else "TP1 +1R"
    final = "TP1" if only_tp1 else "TP2" if s.tp1 is not None else "target"
    hit = (lambda lo, hi, x: lo <= x) if d > 0 else (lambda lo, hi, x: hi >= x)  # price reached x against us
    reach = (lambda lo, hi, x: hi >= x) if d > 0 else (lambda lo, hi, x: lo <= x)  # ... in our favour
    k = start
    if s.tp1_hit is None:
        lo, hi = l[k:end], h[k:end]
        stop_m, tgt_m = hit(lo, hi, s.stop), reach(lo, hi, target)
        lvl_m = reach(lo, hi, level) if partial else np.zeros(len(lo), dtype=bool)
        if k == s.opened and len(lo):
            tgt_m[0] = lvl_m[0] = False  # targets count from the bar after the fill (order inside the bar unknown)
        never = len(lo)
        i_stop, i_tgt, i_lvl = (x if x is not None else never for x in (_first(stop_m), _first(tgt_m), _first(lvl_m)))
        if i_stop < never and i_stop <= i_tgt and i_stop <= i_lvl:
            s.status, s.closed, s.exit, s.r, s.reason = "loss", k + i_stop, s.stop, -1.0, "stop loss"
            return s
        if i_tgt < never and i_tgt <= i_lvl:
            s.status, s.closed, s.exit = "win", k + i_tgt, target
            s.r = round(float(0.5 * half + 0.5 * reward if partial else reward), 3)
            s.reason = f"{tp_name} (50%) lalu {final}" if partial else final
            if partial:
                s.tp1_hit = k + i_tgt
            return s
        if i_lvl >= never:
            return s  # still open
        s.tp1_hit = k + i_lvl
        k = s.tp1_hit + 1
    else:
        k = max(k, s.tp1_hit + 1)
    lo, hi = l[k:end], h[k:end]
    i_be, i_tgt = _first(hit(lo, hi, s.entry)), _first(reach(lo, hi, target))
    if i_be is not None and (i_tgt is None or i_be <= i_tgt):
        s.status, s.closed, s.exit, s.r = "win", k + i_be, s.entry, round(float(0.5 * half), 3)
        s.reason = f"{tp_name} (50%), sisa ditutup di entry (BE)"
    elif i_tgt is not None:
        s.status, s.closed, s.exit, s.r = "win", k + i_tgt, target, round(float(0.5 * half + 0.5 * reward), 3)
        s.reason = f"{tp_name} (50%) lalu {final}"
    return s


def _apply_take(s: Signal) -> Signal:
    """After the simulation, show only the targets the trade used: one TP when `take` is "tp1" or "tp2"."""
    if s.take == "tp1" and s.tp1 is not None:
        s.target, s.tp1, s.manage = s.tp1, None, "none"
    elif s.take == "tp2" and s.tp1 is not None:
        s.tp1, s.manage = None, "none"
    return s


def _swept(d: int, ob, t: int, l, h, c, pivots_low, pivots_high) -> bool:
    """Liquidity sweep: the extreme of the leg that broke structure wicked through a known, untouched pivot of
    the other side and closed back inside on that bar (sell-side grab before a bullish break, and vice versa)."""
    lo = max(0, ob.index - 3)
    if d > 0:
        j = lo + int(np.argmin(l[lo:t + 1]))
        for p in pivots_low:
            if p.confirmed > j or p.index >= j or j - p.index > 120:
                continue
            if l[j] < p.price < c[j] and (j == p.index + 1 or l[p.index + 1:j].min() >= p.price):
                return True
    else:
        j = lo + int(np.argmax(h[lo:t + 1]))
        for p in pivots_high:
            if p.confirmed > j or p.index >= j or j - p.index > 120:
                continue
            if h[j] > p.price > c[j] and (j == p.index + 1 or h[p.index + 1:j].max() <= p.price):
                return True
    return False


# ------------------------------------------------------------------ ICT checklist

DISPLACEMENT_ATR = 1.0  # a displacement candle: body in the break's direction of at least 1 × ATR
NEW_YORK = ZoneInfo("America/New_York")
KILLZONES = ((2 * 60, 5 * 60), (7 * 60, 10 * 60), (13 * 60 + 30, 16 * 60))  # London, NY AM, NY PM (New York minutes)
ICT_CORE = ("sweep", "displacement", "fvg", "zone")  # without these an ICT trader sees no setup


def _displaced(d: int, start: int, t: int, o, c, atr) -> bool:
    """Displacement: the leg that broke structure holds a full-bodied candle in its direction (body ≥ 1 × ATR)."""
    body = (c[start:t + 1] - o[start:t + 1]) * d
    return bool(np.any(body >= DISPLACEMENT_ATR * np.nan_to_num(atr[start:t + 1], nan=np.inf)))


def _in_killzone(t_open: int, step: int) -> bool | None:
    """ICT killzones (New York time, daylight saving included) for intraday bars; None above 1 hour."""
    if step > 3600:
        return None
    now = datetime.fromtimestamp(int(t_open) + step, NEW_YORK)  # the break is known when its bar closes
    minute = now.hour * 60 + now.minute
    return any(a < minute <= b for a, b in KILLZONES)


def ict_grade(checks: dict) -> str:
    """A+ = every ICT condition (core + higher-timeframe bias + killzone where they apply); A = the core model
    (sweep → displacement → MSS with FVG, entry in discount / premium); B = 3 of the 4 core; C = the rest."""
    core = sum(1 for k in ICT_CORE if checks.get(k))
    if core == len(ICT_CORE):
        return "A+" if checks.get("htf") is not False and checks.get("killzone") is not False else "A"
    return "B" if core == len(ICT_CORE) - 1 else "C"


def one_at_a_time(sigs: list[Signal], held: list[tuple[float, float]] = ()) -> list[Signal]:
    """One position at a time: a setup whose entry fills while another trade is still running (entered, not closed)
    is not opened — cancelled with "posisi lain masih berjalan"; its area stays on the chart. A fill on the bar where
    the running trade closes is blocked too (the order inside one bar is unknown). `held` = (opened, closed) bars of
    positions already taken that cannot change (journal rows). Modifies and returns `sigs`."""
    busy = -1.0  # the bar the running trade closes on (inf while it is still open)
    for s in sorted((x for x in sigs if x.opened is not None), key=lambda x: (x.opened, x.created)):
        if s.opened <= busy or any(a <= s.opened <= z for a, z in held):
            s.status, s.closed, s.reason = "cancelled", s.opened, "posisi lain masih berjalan"
            s.opened = s.exit = s.r = None
            continue
        busy = s.closed if s.closed is not None else math.inf
    return sigs


def signals(bars: Bars, p: Params, r: smc.SmcResult | None = None, align: np.ndarray | None = None,
            one_position: bool = True, symbol: str | None = None) -> list[Signal]:
    """Every BOS / CHoCH of the setting's structure becomes a buy (bullish break) or sell (bearish) setup with its
    area, stop and targets — with the rule (Params.follows_rule) none is skipped. The filters of earlier versions
    (one scale, CHoCH only, trend, premium/discount, minimum reward, confluence, higher timeframes) remain for
    research only. `align` (htf_alignment) is recorded on each signal. With `one_position` (default) a setup never
    opens while another trade is running (see one_at_a_time). Chart-pattern settings go to pattern_signals, the
    institutional method (it needs the `symbol`: pip size and digits) to institutional_signals."""
    o, h, l, c = bars.open, bars.high, bars.low, bars.close
    if p.method == "pattern":
        return pattern_signals(bars, p, r, align, one_position)
    if p.method == "institutional":
        return institutional_signals(bars, p, symbol, align)
    if p.method == "ai":
        return ai_signals(bars, p, symbol, align, one_position)
    if r is None:
        r = smc.analyze(o, h, l, c, p.swing, p.internal)
    used = {"internal": ("internal",), "swing": ("swing",), "both": ("swing", "internal")}.get(p.scope, ("internal",))
    structures = [st for st in (r.swing, r.internal) if st.scope in used]
    blocks = {(ob.created, ob.direction, st.scope): ob for st in structures for ob in st.order_blocks}
    # cancel rule: a pending setup is dropped when its own structure (swing or internal) breaks the other way
    against = {(st.scope, d): set() for st in structures for d in (1, -1)}
    seen: set[tuple[int, int]] = set()
    breaks = []
    for st in structures:  # swing first: a bar broken on both scales is one setup, the swing break's
        for brk in st.breaks:
            against[(st.scope, -brk.direction)].add(brk.index)
            if (brk.index, brk.direction) not in seen:
                seen.add((brk.index, brk.direction))
                breaks.append(brk)
    breaks.sort(key=lambda x: x.index)
    hi, lo = _swing_range_at(r) if p.pd_filter else (None, None)
    pivots = r.internal.pivots + r.swing.pivots  # liquidity a sweep can take
    pivots_low = [q for q in pivots if q.kind == "low"]
    pivots_high = [q for q in pivots if q.kind == "high"]
    step = int(np.median(np.diff(bars.time[-60:]))) if len(bars) > 1 else 3600
    if p.confluence in ("fvg", "both"):
        gap_index = {1: sorted((g.index, g.created) for g in r.gaps if g.direction == 1),
                     -1: sorted((g.index, g.created) for g in r.gaps if g.direction == -1)}
    if p.zone == "fvg":
        gaps_by = {d: sorted((g for g in r.gaps if g.direction == d), key=lambda g: g.index) for d in (1, -1)}

    out: list[Signal] = []
    for b in breaks:
        t, d = b.index, b.direction
        ob = blocks.get((t, d, b.scope))
        if ob is None:  # degenerate origin candle: the leg's extreme candle is the area
            start = min(b.pivot_index, t)
            k = start + int(np.argmin(l[start:t + 1]) if d > 0 else np.argmax(h[start:t + 1]))
            ob = smc.OrderBlock(d, float(h[k]), float(l[k]), k, t, b.scope)
        leg_hi, leg_lo = float(h[ob.index:t + 1].max()), float(l[ob.index:t + 1].min())
        extreme, origin = (leg_hi, leg_lo) if d > 0 else (leg_lo, leg_hi)  # the BOS / CHoCH high (low) and its start
        atr_t = float(r.atr[t])
        if not math.isfinite(atr_t) or atr_t <= 0:
            atr_t = max(leg_hi - leg_lo, abs(float(c[t])) * 1e-4) * 0.1
        top, bottom = ob.top, ob.bottom
        if p.zone == "fvg":  # the latest fair value gap of the leg that broke, not yet filled when the break happened
            gap = next((g for g in reversed(gaps_by[d]) if ob.index <= g.index <= t and g.created <= t
                        and (g.filled is None or g.filled > t)), None)
            if gap is not None:
                top, bottom = gap.top, gap.bottom
        else:
            gap = None
        # the stop sits on the ATR band beyond the area: its low − k × ATR (buy) / its high + k × ATR (sell)
        stop = bottom - p.sl_atr * atr_t if d > 0 else top + p.sl_atr * atr_t
        entry = (top + bottom) / 2 if p.entry == "mid" else (top if d > 0 else bottom)
        if (entry - stop) * d <= 0:
            stop = entry - d * p.sl_atr * atr_t
        risk = abs(entry - stop)
        tp1 = None
        if p.target == "liq":  # back to the extreme of the move that broke structure
            target = extreme
        elif p.target == "tp12":  # TP1 at the BOS / CHoCH extreme, TP2 beyond it
            tp1 = extreme if (extreme - entry) * d > 0 else entry + d * risk
            target = tp1 + d * p.ext * (leg_hi - leg_lo)
        else:
            target = entry + d * p.rr * risk
        first = tp1 if tp1 is not None else target
        reward = (0.5 * (tp1 - entry) * d + 0.5 * (target - entry) * d) / risk if tp1 is not None else (target - entry) * d / risk
        aligned = float(align[t]) * d if align is not None else None
        swept = _swept(d, ob, t, l, h, c, pivots_low, pivots_high)
        retrace = (extreme - entry) * d / (leg_hi - leg_lo) if leg_hi > leg_lo else 0.0  # 0 = at TP1, 1 = leg start
        ict = {"sweep": swept, "displacement": _displaced(d, ob.index, t, o, c, r.atr), "fvg": gap is not None,
               "zone": retrace >= 0.5, "ote": 0.62 <= retrace <= 0.79, "retrace": round(float(retrace), 3),
               "htf": None if aligned is None else aligned >= MTF_ALIGNED, "killzone": _in_killzone(bars.time[t], step)}
        ict["grade"] = ict_grade(ict)
        skipped = (  # filters of earlier versions; the rule has none
            (p.kinds == "CHoCH" and b.kind != "CHoCH")
            or (p.trend_filter and b.scope == "internal" and r.swing.trend_history[t] != d)
            or (p.pd_filter and _outside_zone(hi[t], lo[t], entry, d))
            or reward < p.min_rr
            or (tp1 is None and (first - c[t]) * d <= 0)  # one fixed target already behind price
            or (p.confluence in ("sweep", "both") and not swept)
            or (p.confluence in ("fvg", "both") and not _gap_in_leg(gap_index[d], ob.index, t))
            or (p.mtf == "align" and (aligned is None or aligned < MTF_ALIGNED)))
        if skipped:
            continue
        s = Signal(d, b.kind, b.scope, t, float(entry), float(stop), float(target), manage="tp12" if tp1 is not None else p.manage,
                   align=aligned, level=float(b.level), pivot=b.pivot_index, zone_top=float(top), zone_bottom=float(bottom),
                   ict=ict, take=p.take)
        if tp1 is not None:
            s.tp1, s.origin, s.ext = float(tp1), float(origin), float(p.ext)
        out.append(_apply_take(simulate(bars, s, against[(b.scope, d)], p.expiry, p.hold)))
    return one_at_a_time(out) if one_position else out


def _outside_zone(top: float, bottom: float, entry: float, d: int) -> bool:
    """Premium/discount filter: a buy must sit in discount, a sell in premium (no range yet: outside)."""
    if math.isnan(top) or math.isnan(bottom) or top <= bottom:
        return True
    mid = (top + bottom) / 2
    return entry > mid if d > 0 else entry < mid


def _gap_in_leg(gaps: list, start: int, t: int) -> bool:
    k = bisect.bisect_left(gaps, (start, -1))  # first gap of this direction from the leg's start on
    return k < len(gaps) and gaps[k][1] <= t


def _patterns_for(bars: Bars, reversal: float, r: smc.SmcResult | None) -> tuple[list[patterns.Pattern], np.ndarray]:
    """Patterns of one zigzag size, cached on the analysis object a search shares between settings."""
    atr = r.atr if r is not None else indicators.atr(bars.high, bars.low, bars.close, 14)
    cache = r.__dict__.setdefault("_patterns", {}) if r is not None else {}
    if reversal not in cache:
        cache[reversal] = patterns.detect(bars.high, bars.low, bars.close, atr, reversal)
    return cache[reversal], atr


def pattern_signals(bars: Bars, p: Params, r: smc.SmcResult | None = None, align: np.ndarray | None = None,
                    one_position: bool = True) -> list[Signal]:
    """Chart-pattern mode: one trade per pattern breakout (patterns.detect), in the breakout's direction. After the
    breakout, a limit on the broken line waits for the retest ("retest", default; "close" = the breakout close);
    stop on the breakout candle's ATR band (low − `sl_atr` × ATR / high + `sl_atr` × ATR); TP1 = Bulkowski's share
    of the height, TP2 = the full measured move (`take`: both, or only one of them)."""
    found, atr = _patterns_for(bars, p.zz, r)
    h, l, c = bars.high, bars.low, bars.close
    out: list[Signal] = []
    for pat in found:
        t, d = pat.breakout, pat.direction  # t: the breakout candle
        k = pat.confirmed  # the next close confirmed it: the signal (nothing is known before)
        a = float(atr[t]) if np.isfinite(atr[t]) else 0.0
        line_k = pat.level + pat.slope * (k - t)  # where the broken line is on the signal bar
        entry = float(c[k]) if p.entry == "close" else line_k  # default: the retest of the broken line
        # the stop is the ATR band of the breakout candle: below its low for a buy, above its high for a sell
        stop = float(l[t]) - p.sl_atr * a if d > 0 else float(h[t]) + p.sl_atr * a
        if (entry - stop) * d <= 0:
            stop = entry - d * max(p.sl_atr * a, 1e-9)
        if (pat.tp2 - entry) * d <= 0:
            continue  # the breakout bar already ran past the whole measured move: nothing left to trade
        tp1 = pat.tp1 if (pat.tp1 - entry) * d > 0 else entry + d * 0.5 * (pat.tp2 - entry)
        s = Signal(d, pat.name, "pattern", k, entry, float(stop), pat.tp2, manage="tp12", tp1=float(tp1),
                   align=float(align[k]) * d if align is not None else None, level=pat.level, pivot=pat.start,
                   fill="close" if p.entry == "close" else "limit", take=p.take,
                   pattern={"kind": pat.kind, "name": pat.name, "height": pat.height, "pct": pat.pct,
                            "points": pat.points, "lines": pat.lines})
        if p.entry != "close" and pat.slope:
            s.entry_slope, s.entry_line0 = pat.slope, line_k
        out.append(_apply_take(simulate(bars, s, set(), p.expiry, p.hold)))
    return one_at_a_time(out) if one_position else out


def ai_fee(symbol: str | None, price: float) -> float:
    """Round-trip trading cost of one STRATEGI AI trade of `symbol` at `price` (ai_strategy.cost)."""
    inst = instruments.find(symbol) if symbol else None
    return ai_strategy.cost(symbol or "", inst.market if inst else "", price)


def ai_net(s: Signal, fee: float) -> Signal:
    """R of a STRATEGI AI trade after costs: measured from the price actually paid (the limit plus the round-trip
    cost), in units of the stop distance from that price — the target is placed from it, so a win is the planned
    reward, a stop −1 R, a time exit whatever is left after the cost."""
    if s.r is None or s.exit is None:
        return s
    paid = s.entry + s.direction * fee
    risk = abs(paid - s.stop)
    if risk > 0:
        s.r = round(float((s.exit - paid) * s.direction / risk), 3)
    return s


def ai_signals(bars: Bars, p: Params, symbol: str | None, align: np.ndarray | None = None,
               one_position: bool = True) -> list[Signal]:
    """STRATEGI AI: the setups of ai_strategy as limit orders with the target and stop measured from the price paid
    (limit + round-trip cost), simulated like every other trade (fill, stop first when a bar touches both, time exit
    after `hold` bars), R after costs. A setup whose target would mostly pay the cost (cost ≥ 35 % of the target) is
    not traded."""
    o, h, l, c = bars.open, bars.high, bars.low, bars.close
    out = []
    for i, d, limit, a, why in ai_strategy.setups(o, h, l, c, p.trigger, p.trig, p.pull, p.side, p.trend_len):
        fee = ai_fee(symbol, limit)
        if fee >= 0.35 * p.tp_atr * a:
            continue
        paid = limit + d * fee
        s = Signal(d, p.trigger, "ai", i, float(limit), float(paid - d * p.sl_atr * a), float(paid + d * p.tp_atr * a),
                   manage="none", reason=f"{ai_strategy.LABELS[p.trigger]}: {why}",
                   align=None if align is None else float(align[i]) * d)
        simulate(bars, s, set(), p.expiry, p.hold)
        out.append(ai_net(s, fee))
    return one_at_a_time(out) if one_position else out


INST_STATUS = {"open": "open", "LOSS": "loss", "BE": "be", "WIN_BE": "win", "WIN_HALF": "win", "WIN_FULL": "win",
               "TIMEOUT": "timeout", "WIN": "win", "SESSION_CLOSE": "timeout", "PROFIT_TRAIL": "win", "TP_MAX": "win"}
INST_EXIT = {"LOSS": "stop loss", "BE": "stop sudah di entry lalu kena: break-even",
             "WIN_BE": "TP1 (50%), sisa ditutup di entry (BE)", "WIN_HALF": "TP1 (50%), sisa kena stop awal",
             "WIN_FULL": "TP1 (50%) lalu TP2", "TIMEOUT": "{limit} tanpa SL/TP: ditutup di harga pasar",
             "WIN": "target: sisi lain range Asia", "SESSION_CLOSE": "16:00 UTC / 28 candle: ditutup di harga pasar",
             "PROFIT_TRAIL": "trailing stop (EMA21) kena dengan profit", "TP_MAX": "target 3,5R"}
SINGLE_TARGET = ("SESSION_RANGE", "ULTIMATE")  # one target, no TP1 half


def _time_limit(strategy: str) -> str:
    if strategy == "H1_FLOW":
        return f"{institutional._TP12['H1_FLOW'][2]} candle H1"
    if strategy == "ULTIMATE":
        return f"{institutional.ULTIMATE_LIMIT} candle"
    if strategy in institutional._TP12:
        return f"{institutional._TP12[strategy][2]} candle"
    return f"{institutional.BT_TIMEOUT} candle"


def institutional_signals(bars: Bars, p: Params, symbol: str | None, align: np.ndarray | None = None) -> list[Signal]:
    """The new strategy on M15 bars: the repository's backtester (institutional.backtest, one trade at a time and a
    day), with the H1 trend and the previous day's pivots summed from the same bars. Entry at the close of the
    signal bar."""
    if not symbol or not institutional.supported(symbol):
        raise LabInvalid(f"Strategi institusional tidak tersedia untuk {symbol or 'aset ini'} (hanya 28 pair forex, emas, perak).")
    if p.strategy in institutional.RESEARCH:  # a research script's strategy: its own fixed rules
        trades = institutional.research(symbol, bars, p.strategy)
    else:
        trades = institutional.backtest(symbol, bars, institutional.hourly(bars), institutional.daily(bars), p.strategy,
                                        min_rr=p.min_rr, require_killzone=p.killzone, breakeven=p.breakeven)
    return [inst_signal(a, p, symbol, align) for a in trades]


def inst_signal(a: institutional.Trade, p: Params, symbol: str, align: np.ndarray | None = None) -> Signal:
    """A backtester trade as a training signal (filled at the close of its signal bar)."""
    pip = institutional.pip_size(symbol)
    be = a.be_index if a.be_index is not None else (a.tp1_index if "stop" in a.notes else None)
    single = a.strategy in SINGLE_TARGET
    exit_text = INST_EXIT.get(a.status, "").format(limit=_time_limit(a.strategy))
    s = Signal(a.direction, a.strategy, "institutional", a.index, float(a.entry), float(a.stop), float(a.tp2),
               status=INST_STATUS[a.status], manage="institutional", opened=a.index, closed=a.closed,
               exit=None if a.exit is None else float(a.exit), r=None if a.r is None else float(a.r),
               reason=a.reason + (f" → {exit_text}" if exit_text else ""),
               align=None if align is None else float(align[a.index]) * a.direction, tp1=None if single else float(a.tp1),
               level=None if a.level is None else float(a.level), tp1_hit=a.tp1_index, fill="close", take="both")
    s.be_hit = be
    if a.strategy == "ULTIMATE":  # its stop locks +0.2R (then trails EMA21), not entry + spread
        be_price = a.entry + a.direction * (a.sl_pips * institutional.ULTIMATE_LOCK[1] * pip)
    else:
        be_price = a.entry + a.direction * institutional.SPREAD_PIPS * pip
    tp1_r = institutional._TP12[a.strategy][0] if a.strategy in institutional._TP12 else p.min_rr
    s.inst = {"oneR": float(a.one_r), "slPips": float(a.sl_pips), "strategy": a.strategy, "breakeven": p.breakeven,
              "minRr": float(tp1_r), "killzone": bool(p.killzone), "status": a.status,
              "pnl": None if a.pnl is None else float(a.pnl), "bePrice": float(be_price)}
    keep = {k: float(v) for k, v in a.notes.items() if k in ("mid", "rr", "lock")}
    if keep:
        s.inst["notes"] = keep  # what the research strategy needs to advance the trade on its own (resume)
    return s


def inst_trade(row: dict, index: int) -> institutional.Trade:
    """A journal row back as a backtester trade at its signal bar `index` (to advance it on its own)."""
    x = row.get("inst") or {}
    tp1 = row["tp1"] if row.get("tp1") is not None else row["target"]  # one-target strategies store no TP1
    return institutional.Trade(int(row["direction"]), row.get("kind") or x.get("strategy") or "MTF_TREND", index,
                               float(row["entry"]), float(row["stop"]), float(tp1), float(row["target"]),
                               float(x["oneR"]), float(x["slPips"]), "", notes=dict(x.get("notes") or {}))


def inst_report(sigs: list[Signal], split_t: int, times: np.ndarray) -> dict:
    """The institutional trades as the repository reports them (10 000 balance, 1 % risk, compounded), for all
    trades and out of sample, with the results per strategy."""
    def rep_of(xs):
        closed = [types.SimpleNamespace(r=x.r, pnl=(x.inst or {}).get("pnl", x.r)) for x in xs if x.status in CLOSED]
        return institutional.summary(closed)
    oos = [x for x in sigs if times[x.created] >= split_t]
    return {"all": rep_of(sigs), "outOfSample": rep_of(oos),
            "strategies": {name: metrics([x for x in sigs if x.kind == name]) for name in institutional.ALL_STRATEGIES
                           if any(x.kind == name for x in sigs)}}


def pattern_json(s: Signal, times: np.ndarray) -> dict | None:
    """The pattern of a signal for the chart, bar indices → times."""
    if not s.pattern:
        return None
    at = lambda i: int(times[min(max(int(i), 0), len(times) - 1)])  # noqa: E731
    return {**{k: s.pattern[k] for k in ("kind", "name", "height", "pct")},
            "points": [[at(i), float(v)] for i, v in s.pattern["points"]],
            "lines": [[[at(i0), float(v0)], [at(i1), float(v1)]] for (i0, v0), (i1, v1) in s.pattern["lines"]]}


def pattern_metrics(items: list) -> list[dict]:
    """Results per chart pattern and breakout direction (signals or chart rows). Every pattern and direction the
    engine trades is listed, with 0 trades when it did not occur in the data, so the table is always complete."""
    groups: dict[tuple[str, int], list] = {(kind, d): [] for kind, sides in patterns.MEASURE.items()
                                           for d in (1, -1) if d in sides}
    for x in items:
        sig = isinstance(x, Signal)
        pat = x.pattern if sig else x.get("pattern")
        if pat:
            groups.setdefault((pat["kind"], x.direction if sig else x["direction"]), []).append(x)
    out = []
    for (kind, d), xs in groups.items():
        rs = [(x.r if isinstance(x, Signal) else x["r"]) or 0.0 for x in xs
              if (x.status if isinstance(x, Signal) else x["status"]) in CLOSED]
        wins = sum(1 for v in rs if v > 0)
        out.append({"kind": kind, "name": patterns.NAMES.get(kind, kind), "direction": d, "trades": len(rs),
                    "wins": wins, "winRate": round(wins / len(rs), 4) if rs else None,
                    "expectancyR": round(float(np.mean(rs)), 3) if rs else None})
    return out


def metrics(sigs: list[Signal]) -> dict:
    closed = [s for s in sigs if s.status in CLOSED]
    wins = sum(1 for s in closed if (s.r or 0) > 0)
    rs = [s.r or 0.0 for s in closed]
    gross_win = sum(x for x in rs if x > 0)
    gross_loss = -sum(x for x in rs if x < 0)
    equity = np.cumsum(rs) if rs else np.array([0.0])
    drawdown = float(np.max(np.maximum.accumulate(equity) - equity)) if rs else 0.0
    n = len(closed)
    flat = sum(1 for x in rs if x == 0)
    return {
        "signals": len(sigs), "trades": n, "wins": wins, "losses": n - wins - flat, "breakevens": flat,
        "cancelled": sum(1 for s in sigs if s.status == "cancelled"),
        "winRate": round(wins / n, 4) if n else None, "winRateLow": round(wilson_low(wins, n), 4) if n else None,
        "expectancyR": round(float(np.mean(rs)), 3) if rs else None, "totalR": round(float(sum(rs)), 2),
        "profitFactor": round(float(gross_win / gross_loss), 2) if gross_loss else (None if not gross_win else 99.0),
        "maxDrawdownR": round(drawdown, 2),
    }


GRADES = ("A+", "A", "B", "C")


def grade_metrics(items: list) -> dict:
    """Results per ICT grade (signals or journal / chart rows), plus "ICT" = the full model (A+ and A)."""
    def grade(x):
        return (x.ict if isinstance(x, Signal) else x.get("ict") or {}).get("grade")

    def closed(xs):
        rs = [(x.r if isinstance(x, Signal) else x["r"]) or 0.0 for x in xs
              if (x.status if isinstance(x, Signal) else x["status"]) in CLOSED]
        wins = sum(1 for v in rs if v > 0)
        return {"trades": len(rs), "wins": wins, "winRate": round(wins / len(rs), 4) if rs else None,
                "expectancyR": round(float(np.mean(rs)), 3) if rs else None}

    out = {g: closed([x for x in items if grade(x) == g]) for g in GRADES}
    out["ICT"] = closed([x for x in items if grade(x) in ("A+", "A")])
    return out


def wilson_low(wins: int, n: int, z: float = 1.0) -> float:
    """Lower bound of the win rate (Wilson interval): small samples cannot look better than they are."""
    if n == 0:
        return 0.0
    p = wins / n
    denom = 1 + z * z / n
    centre = p + z * z / (2 * n)
    margin = z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n))
    return (centre - margin) / denom


AI_SPLIT = (0.55, 0.75)  # STRATEGI AI: learned < 55 % ≤ chosen < 75 % ≤ gated (a test the choice never saw)


def walk_forward(bars: Bars, p: Params, r: smc.SmcResult | None = None, align: np.ndarray | None = None,
                 symbol: str | None = None) -> dict:
    sigs = signals(bars, p, r, align, symbol=symbol)
    if p.method == "ai":  # three parts: the tuner chooses on "validation", the 80 % gate reads "outOfSample"
        t0, t1 = bars.time[0], bars.time[-1]
        a, b = t0 + (t1 - t0) * AI_SPLIT[0], t0 + (t1 - t0) * AI_SPLIT[1]
        return {"inSample": metrics([s for s in sigs if bars.time[s.created] < a]),
                "validation": metrics([s for s in sigs if a <= bars.time[s.created] < b]),
                "outOfSample": metrics([s for s in sigs if bars.time[s.created] >= b]), "all": metrics(sigs)}
    split_t = bars.time[0] + (bars.time[-1] - bars.time[0]) * SPLIT
    ins = [s for s in sigs if bars.time[s.created] < split_t]
    oos = [s for s in sigs if bars.time[s.created] >= split_t]
    return {"inSample": metrics(ins), "outOfSample": metrics(oos), "all": metrics(sigs)}


_breaths = itertools.count()


def _breathe() -> None:
    """Long searches run in a background thread; a short pause every 25 evaluations lets the engine's web server
    (same process, same interpreter lock) keep answering the app's requests."""
    if next(_breaths) % 25 == 0:
        time.sleep(0.002)


MAX_LEVEL = 2  # search levels: 0 = base grid; while a pair stays below its goal its next search widens


def _grid(tf_key: str, level: int = 0, method: str = "smc"):
    """Settings the tuner tries — all follow the rule (every BOS / CHoCH traded from its FVG area, stop on the ATR
    band, TP1 at the break's extreme, TP2 beyond, no time exit); only how is tuned: pivot lengths, entry in the
    area, ATR band multiple, TP2 distance, expiry. Level 1 adds more band multiples and TP2 distances and the area's
    edge; level 2 other pivot lengths and a shorter expiry (54 → 360 → 900 settings)."""
    if method == "pattern":
        yield from _pattern_grid(tf_key, level)
        return
    if method == "institutional":
        yield from _institutional_grid(level)
        return
    if method == "ai":
        yield from _ai_grid(tf_key, level)
        return
    base = default_params(tf_key)
    lengths = {(base.swing, base.internal), (max(4, base.swing - 4), base.internal), (base.swing + 4, base.internal + 1)}
    stops, exts, entries, expiries = (2.0, 3.0, 3.5), (0.382, 0.618, 1.0), ("mid",), (base.expiry, base.expiry * 2)
    if level >= 1:  # ATR band multiples and TP2 distances
        stops, exts, entries = (1.5, 2.0, 2.5, 3.0, 3.5, 4.0), (0.272, 0.382, 0.618, 1.0, 1.618), ("mid", "edge")
    if level >= 2:
        lengths |= {(max(3, base.swing - 7), max(2, base.internal - 1)), (base.swing + 8, base.internal + 2)}
        expiries += (max(5, base.expiry // 2),)
    for (swing, internal), entry, sl_atr, ext, expiry in itertools.product(sorted(lengths), entries, stops, exts, expiries):
        yield replace(base, swing=swing, internal=internal, entry=entry, sl_atr=sl_atr, ext=ext, expiry=expiry)


def _pattern_grid(tf_key: str, level: int = 0):
    """Chart-pattern settings — entry and targets stay as chosen, the stop stays on the breakout candle's ATR band;
    tuned: the zigzag turn (pattern size), the ATR band multiple, how long the retest may take
    (9 → 30 → 90 settings)."""
    base = pattern_params(tf_key)
    sizes, stops, expiries = (1.5, 2.0, 3.0), (1.5, 2.0, 2.5), (base.expiry,)
    if level >= 1:
        sizes, stops = (1.5, 2.0, 2.5, 3.0, 4.0), (1.0, 1.5, 2.0, 2.5, 3.0, 3.5)
    if level >= 2:
        expiries = (max(5, base.expiry // 2), base.expiry, base.expiry * 2)
    for zz, sl_atr, expiry in itertools.product(sizes, stops, expiries):
        yield replace(base, zz=zz, sl_atr=sl_atr, expiry=expiry)


def _institutional_grid(level: int = 0):
    """The new strategy's settings — the rules stay the repository's. Every strategy it backtests: the backtester's
    MTF_TREND and SESSION_TARGET with the three break-even modes of its research (+1R, only after TP1, none), and the
    strategies of its research scripts (TREND_FVG, MTF_MOMENTUM, H1_FLOW, SESSION_RANGE, ULTIMATE, OPTIMIZED, SNIPER),
    each with its own fixed rules; level 1 adds TP1 at 1.8R (its scalper and research) besides 2R to the backtester's
    two; level 2 also lets those two trade outside the peak windows (6 + 7 → 12 + 7 → 24 + 7 settings)."""
    base = institutional_params()
    rrs, zones = (base.min_rr,), (True,)
    if level >= 1:
        rrs = (1.8, base.min_rr)
    if level >= 2:
        zones = (True, False)
    for name, be, rr, kz in itertools.product(institutional.BT_STRATEGIES, institutional.BE_MODES, rrs, zones):
        yield replace(base, strategy=name, breakeven=be, min_rr=rr, killzone=kz)
    for name in institutional.RESEARCH:
        yield replace(base, strategy=name)


def _ai_grid(tf_key: str, level: int = 0):
    """STRATEGI AI's evolution: the four setups with their thresholds, the target and the stop in ATR; level 1 adds a
    nearer and a farther target and a tighter stop (24 → 54 settings). The tuner keeps the setting with the best lower
    bound of its win rate (positive expectancy after costs) on the validation part; the 80 % gate decides whether it
    is traded (evidence)."""
    base = ai_params(tf_key)
    thresholds = {"RSI2": (5.0, 10.0), "BAND": (2.0, 2.5), "EMA": (0.0,), "SWEEP": (0.0,)}
    targets, stops = (0.5, 0.8), (2.0, 3.0)
    if level >= 1:  # level 2 stays level 1: trading one side only fitted the history and failed on unseen bars
        targets, stops = (0.4, 0.6, 1.0), (1.5, 2.5, 3.5)
    for trigger, levels in thresholds.items():
        for trig, tp, sl in itertools.product(levels, targets, stops):
            yield replace(base, trigger=trigger, trig=trig, tp_atr=tp, sl_atr=sl)


def grid_size(tf_key: str, level: int = 0, method: str = "smc") -> int:
    return sum(1 for _ in _grid(tf_key, level, method))


def _score(m: dict, min_trades: int) -> float:
    if m["trades"] < min_trades or (m["expectancyR"] or 0) <= 0:
        return -1.0
    return wilson_low(m["wins"], m["trades"], ADOPT_Z)


def tune(bars: Bars, tf_key: str, current: Params, align: np.ndarray | None = None, level: int = 0,
         symbol: str | None = None) -> tuple[Params, dict, dict]:
    """(best params, its walk-forward report, the current params' report); `level` widens the search (see _grid).
    The institutional method needs the `symbol`."""
    level = max(0, min(MAX_LEVEL, level))
    analyses: dict[tuple[int, int], smc.SmcResult] = {}

    def analysis_for(p: Params) -> smc.SmcResult | None:
        if p.method in ("institutional", "ai"):
            return None  # their own indicators, no SMC structure
        key = (p.swing, p.internal)
        if key not in analyses:
            analyses[key] = smc.analyze(bars.open, bars.high, bars.low, bars.close, p.swing, p.internal)
        return analyses[key]

    current_report = walk_forward(bars, current, analysis_for(current), align, symbol)

    def evaluate(p: Params):
        _breathe()
        report = walk_forward(bars, p, analysis_for(p), align, symbol)
        return _score(report["inSample"], MIN_IS_TRADES), p, report

    # the viewer's choices stay: targets used and, for chart patterns, the entry (retest / breakout close)
    candidates = (replace(q, take=current.take, **({"entry": current.entry} if current.method == "pattern" else {}))
                  for q in _grid(tf_key, level, current.method))
    ranked = sorted((evaluate(p) for p in candidates), key=lambda x: x[0], reverse=True)
    # STRATEGI AI chooses on its validation part, so its out-of-sample part (the 80 % gate) stays unseen by the choice
    chosen_on = "validation" if current.method == "ai" else "outOfSample"
    best, best_report, best_oos = current, current_report, _score(current_report[chosen_on], MIN_OOS_TRADES)
    for is_score, p, report in ranked[:8]:
        if is_score < 0:
            break
        oos_score = _score(report[chosen_on], MIN_OOS_TRADES)
        if oos_score > best_oos + MIN_IMPROVEMENT:
            best, best_report, best_oos = p, report, oos_score
    return best, best_report, current_report


# ------------------------------------------------------------------ group learning (market × timeframe)

GROUP_SPLIT = (0.60, 0.80)  # per asset timeline: train < 60 % ≤ validation < 80 % ≤ test
GROUP_MAX_PAIRS = 150
GROUP_MIN_PAIRS = 5
GROUP_MIN_TRAIN = 40
GROUP_MIN_VALID = 15
QUALIFY_LOW = 0.50  # qualified = lower bound (z = 1) of the win rate ≥ 50 % with positive expectancy
QUALIFY_MIN_TRADES = {"asset": 8, "group": 30, "default": 8}
# Precision modes: a qualified setting must also prove at least this lower bound (z = 1) of its win rate.
PRECISION_MODES = (("normal", "NORMAL", QUALIFY_LOW), ("ketat", "KETAT", 0.65), ("sangat", "SANGAT KETAT", 0.80))


def _parts(bars: Bars, sigs: list[Signal]) -> tuple[list, list, list]:
    t0, t1 = float(bars.time[0]), float(bars.time[-1])
    a, b = t0 + (t1 - t0) * GROUP_SPLIT[0], t0 + (t1 - t0) * GROUP_SPLIT[1]
    train = [s for s in sigs if bars.time[s.created] < a]
    valid = [s for s in sigs if a <= bars.time[s.created] < b]
    test = [s for s in sigs if bars.time[s.created] >= b]
    return train, valid, test


def tune_group(pairs: list[tuple[str, Bars]], tf_key: str, current: Params) -> tuple[Params, dict, dict]:
    """Pool every asset of a market & timeframe: rank parameter sets on the train part, choose on the validation
    part, report on the untouched test part (so the reported win rate is not inflated by the selection)."""
    analyses: dict[tuple[str, int, int], smc.SmcResult] = {}

    def pooled(p: Params) -> dict:
        _breathe()
        train, valid, test = [], [], []
        for sym, bars in pairs:
            key = (sym, p.swing, p.internal)
            if p.method not in ("institutional", "ai") and key not in analyses:
                analyses[key] = smc.analyze(bars.open, bars.high, bars.low, bars.close, p.swing, p.internal)
            a, b, c = _parts(bars, signals(bars, p, analyses.get(key), symbol=sym))
            train += a
            valid += b
            test += c
        return {"train": metrics(train), "valid": metrics(valid), "test": metrics(test), "pairs": len(pairs),
                "basis": basis_of(current.method)}

    def evaluate(p: Params):
        report = pooled(p)
        return _score(report["train"], GROUP_MIN_TRAIN), p, report

    current_report = pooled(current)
    current_report["basis"] = basis_of(current.method)
    ranked = sorted((evaluate(p) for p in _grid(tf_key, 0, current.method)), key=lambda x: x[0], reverse=True)
    best, best_report = current, current_report
    best_valid = _score(current_report["valid"], GROUP_MIN_VALID)
    for train_score, p, report in ranked[:10]:
        if train_score < 0:
            break
        valid_score = _score(report["valid"], GROUP_MIN_VALID)
        if valid_score > best_valid + 0.01:
            best, best_report, best_valid = p, report, valid_score
    return best, best_report, current_report


# ------------------------------------------------------------------ persistence

_db_lock = threading.Lock()
_conns: dict[str, sqlite3.Connection] = {}  # one database per strategy (DB_FILES): their records never mix
# Parameters are inherited: an asset's own upgrade, else its market & timeframe group, else the default. Per method:
_params: dict[str, dict[tuple[str, str], tuple[int, Params, dict]]] = {m: {} for m in METHODS}  # (symbol, tf) -> (version, params, report)
_groups: dict[str, dict[tuple[str, str], tuple[int, Params, dict]]] = {m: {} for m in METHODS}  # (market, tf) -> (version, params, pooled report)
_evals: dict[str, dict[tuple[str, str], dict]] = {m: {} for m in METHODS}  # latest walk-forward of each pair's active parameters


def reset_state() -> None:
    """Close every strategy's database and forget what was loaded from it (tests, a changed data folder)."""
    with _db_lock:
        for conn in _conns.values():
            conn.close()
        _conns.clear()
        for store in (_params, _groups, _evals):
            for m in METHODS:
                store[m].clear()
    strategy.forget()


def _group_key(market: str) -> str:
    return f"@{market}"


def _columns(db: sqlite3.Connection, table: str) -> set[str]:
    return {row[1] for row in db.execute(f"PRAGMA table_info({table})")}


def _db(method: str = "smc") -> sqlite3.Connection:
    """The database of one strategy (opened, migrated and loaded on first use); call with _db_lock held."""
    conn = _conns.get(method)
    if conn is None:
        conn = sqlite3.connect(paths.data_dir() / DB_FILES[method], check_same_thread=False, timeout=30)
        _conn = conn
        _conn.execute("PRAGMA journal_mode=WAL")
        _conn.executescript("""
            CREATE TABLE IF NOT EXISTS signals (
                id TEXT PRIMARY KEY, symbol TEXT, market TEXT, tf TEXT, version INTEGER, direction INTEGER, kind TEXT,
                scope TEXT, created_t INTEGER, first_seen INTEGER, entry REAL, stop REAL, target REAL, expiry_t INTEGER,
                status TEXT, opened_t INTEGER, closed_t INTEGER, exit REAL, r REAL, reason TEXT, updated INTEGER);
            CREATE INDEX IF NOT EXISTS signals_asset ON signals(symbol, tf, created_t);
            CREATE INDEX IF NOT EXISTS signals_status ON signals(status, closed_t);
            CREATE TABLE IF NOT EXISTS params (
                symbol TEXT, tf TEXT, version INTEGER, params TEXT, report TEXT, created INTEGER,
                PRIMARY KEY (symbol, tf, version));
            CREATE TABLE IF NOT EXISTS upgrades (
                id INTEGER PRIMARY KEY AUTOINCREMENT, symbol TEXT, tf TEXT, from_version INTEGER, to_version INTEGER,
                before TEXT, after TEXT, params TEXT, created INTEGER);
            CREATE TABLE IF NOT EXISTS tracking (symbol TEXT, tf TEXT, since INTEGER, last_tuned INTEGER,
                PRIMARY KEY (symbol, tf));
            -- the trade dictionary: every closed trade of each pair's active setting on the history it was trained on,
            -- with its context; rows outside the latest history window are kept, so it only grows
            CREATE TABLE IF NOT EXISTS patterns (
                symbol TEXT, market TEXT, tf TEXT, created_t INTEGER, direction INTEGER, kind TEXT, scope TEXT,
                status TEXT, r REAL, sample TEXT, align REAL, version INTEGER, recorded INTEGER,
                PRIMARY KEY (symbol, tf, created_t, direction));
            CREATE INDEX IF NOT EXISTS patterns_market ON patterns(market, tf, sample);
        """)
        # additive migrations of journals written by earlier versions
        if "qualified" not in _columns(_conn, "signals"):
            _conn.execute("ALTER TABLE signals ADD COLUMN qualified INTEGER")
        for column, kind in (("quality", "REAL"), ("manage", "TEXT"), ("align", "REAL"), ("news", "REAL"), ("tp1", "REAL"),
                             ("origin", "REAL"), ("ext", "REAL"), ("zone_top", "REAL"), ("zone_bottom", "REAL"),
                             ("ict", "TEXT"), ("tp1_t", "INTEGER"), ("be_t", "INTEGER"), ("inst", "TEXT")):
            if column not in _columns(_conn, "signals"):
                _conn.execute(f"ALTER TABLE signals ADD COLUMN {column} {kind}")
        if "level" not in _columns(_conn, "tracking"):
            _conn.execute("ALTER TABLE tracking ADD COLUMN level INTEGER DEFAULT 0")
        if "report" not in _columns(_conn, "tracking"):
            _conn.execute("ALTER TABLE tracking ADD COLUMN report TEXT")
        upgraded = {(s, tf) for s, tf in _conn.execute("SELECT DISTINCT symbol, tf FROM upgrades")}
        for symbol, tf, version, params, report in _conn.execute(
                "SELECT symbol, tf, version, params, report FROM params p WHERE version = "
                "(SELECT MAX(version) FROM params q WHERE q.symbol = p.symbol AND q.tf = p.tf)"):
            raw = json.loads(params)
            if raw.get("inherit"):
                continue  # the asset went back to its group's parameters
            entry = (version, Params(**raw), json.loads(report or "{}"))
            if not entry[1].follows_rule or store_of(entry[1]) != method:
                continue  # an earlier version's setting (skipped breaks / other targets): the rule replaces it
            if symbol.startswith("@"):
                _groups[method][(symbol[1:], tf)] = entry
            elif (symbol, tf) in upgraded or entry[1] != default_for(method, tf):
                _params[method][(symbol, tf)] = entry  # earlier versions also stored un-upgraded defaults: not overrides
        for symbol, tf, report in _conn.execute("SELECT symbol, tf, report FROM tracking WHERE report IS NOT NULL"):
            _evals[method][(symbol, tf)] = json.loads(report)
        _conn.commit()
        _conns[method] = conn
    return conn


def _market_of(symbol: str) -> str:
    inst = instruments.find(symbol)
    return inst.market if inst else ""


def method_of(symbol: str, tf: str, method: str | None = None) -> str:
    """The strategy whose records a pair uses: `method` when given ("smc" / "institutional"), else the chosen one."""
    if method in METHODS:
        return method
    return strategy.method_for(symbol, tf)


def active(symbol: str, tf: str, method: str | None = None) -> tuple[str, int, Params]:
    """(source, version, params) — source: "asset" (own upgrade), "group" (market & timeframe) or "default"; of the
    pair's strategy (method_of)."""
    method = method_of(symbol, tf, method)
    with _db_lock:
        _db(method)
        own = _params[method].get((symbol, tf))
        group = _groups[method].get((_market_of(symbol), tf))
    if own:
        return "asset", own[0], own[1]
    if group:
        return "group", group[0], group[1]
    return "default", 0, default_for(method, tf)


def evidence(symbol: str, tf: str, method: str | None = None) -> dict:
    """What the active parameters of a pair have proven out of sample, and whether its signals qualify."""
    method = method_of(symbol, tf, method)
    source, _, _ = active(symbol, tf, method)
    own_eval = (_evals[method].get((symbol, tf)) or {}).get("outOfSample") or {}
    if source == "asset":
        m = ((_params[method].get((symbol, tf)) or (0, None, {}))[2] or {}).get("outOfSample") or own_eval
    elif source == "group":
        m = ((_groups[method].get((_market_of(symbol), tf)) or (0, None, {}))[2] or {}).get("test") or {}
    else:
        m = own_eval
    trades, wins = m.get("trades", 0) or 0, m.get("wins", 0) or 0
    low = wilson_low(wins, trades) if trades else 0.0
    if method == "ai":  # STRATEGI AI trades only behind its 80 % gate, and pauses when its live trades fall below it
        own_valid = (_evals[method].get((symbol, tf)) or {}).get("validation") or {}
        if source == "asset":
            v = ((_params[method].get((symbol, tf)) or (0, None, {}))[2] or {}).get("validation") or own_valid
        elif source == "group":
            v = ((_groups[method].get((_market_of(symbol), tf)) or (0, None, {}))[2] or {}).get("valid") or {}
        else:
            v = own_valid
        qualified = ai_strategy.gate(m, v, low)
        own_n, own_w = own_eval.get("trades", 0) or 0, own_eval.get("wins", 0) or 0
        if qualified and source == "group" and own_n >= ai_strategy.GATE_MIN_TRADES and own_w / own_n < ai_strategy.GATE_WIN_RATE:
            qualified = False  # the market's setting stays below the gate on this asset
        guard = ai_guard(symbol, tf)
        return {"source": source, "trades": trades, "wins": wins, "winRate": round(wins / trades, 4) if trades else None,
                "winRateLow": round(low, 4) if trades else None, "expectancyR": m.get("expectancyR"),
                "qualified": qualified and not guard["paused"], "passed": qualified, "paused": guard["paused"],
                "gate": ai_strategy.GATE_WIN_RATE, "liveGuard": guard, "method": method}
    qualified = trades >= QUALIFY_MIN_TRADES[source] and low >= QUALIFY_LOW and (m.get("expectancyR") or 0) > 0
    # a group setting that clearly fails on this particular asset does not qualify it
    if qualified and source == "group" and own_eval.get("trades", 0) >= 8 and (own_eval.get("expectancyR") or 0) <= 0:
        qualified = False
    return {"source": source, "trades": trades, "wins": wins, "winRate": round(wins / trades, 4) if trades else None,
            "winRateLow": round(low, 4) if trades else None, "expectancyR": m.get("expectancyR"), "qualified": qualified,
            "method": method}


_ai_live = {"at": 0.0, "rows": {}}  # closed traded STRATEGI AI rows per pair, newest first (read once a minute)
AI_LIVE_TTL = 60.0


def _ai_closed_rows() -> dict[tuple[str, str], list[tuple[int, float]]]:
    now = time.monotonic()
    if now - _ai_live["at"] > AI_LIVE_TTL:
        with _db_lock:
            rows = _db("ai").execute("SELECT symbol, tf, version, r FROM signals WHERE qualified=1 AND status IN "
                                     "('win', 'loss', 'be', 'timeout') ORDER BY closed_t DESC").fetchall()
        by_pair: dict[tuple[str, str], list[tuple[int, float]]] = {}
        for symbol, tf, version, r in rows:
            by_pair.setdefault((symbol, tf), []).append((version, r or 0.0))
        _ai_live.update(at=now, rows=by_pair)
    return _ai_live["rows"]


def ai_guard(symbol: str, tf: str) -> dict:
    """STRATEGI AI's live guard: the last LIVE_WINDOW closed trades the pair took with its active setting; the pair
    is paused (its signals no longer traded, and it is re-tuned first) once LIVE_MIN_TRADES or more of them are below
    the 80 % gate."""
    _, version, _ = active(symbol, tf, "ai")
    rows = [r for v, r in _ai_closed_rows().get((symbol, tf), []) if v == version][:ai_strategy.LIVE_WINDOW]
    n, wins = len(rows), sum(1 for r in rows if r > 0)
    paused = n >= ai_strategy.LIVE_MIN_TRADES and wins / n < ai_strategy.GATE_WIN_RATE
    return {"trades": n, "wins": wins, "winRate": round(wins / n, 4) if n else None, "paused": paused}


def pivot_lengths(symbol: str, tf: str) -> tuple[int, int] | None:
    """Tuned swing/internal pivot lengths for the chart & screener SMC (None = timeframe default)."""
    source, _, p = active(symbol, tf, "smc")
    return None if source == "default" else (p.swing, p.internal)


def _since(symbol: str, tf: str, now: int, method: str = "smc") -> int:
    row = _db(method).execute("SELECT since FROM tracking WHERE symbol=? AND tf=?", (symbol, tf)).fetchone()
    if row:
        return row[0]
    _db(method).execute("INSERT INTO tracking(symbol, tf, since, last_tuned) VALUES (?,?,?,0)", (symbol, tf, now))
    return now


# ------------------------------------------------------------------ live journal

SIGNAL_COLUMNS = ["id", "symbol", "market", "tf", "version", "direction", "kind", "scope", "created_t", "first_seen", "entry",
                  "stop", "target", "expiry_t", "status", "opened_t", "closed_t", "exit", "r", "reason", "updated", "qualified",
                  "quality", "manage", "align", "news", "tp1", "origin", "ext", "zone_top", "zone_bottom", "ict", "tp1_t",
                  "be_t", "inst"]


def _sid(symbol: str, tf: str, s: Signal, t: int) -> str:
    return f"{symbol}|{tf}|{t}|{s.direction}|{s.scope}"


def closed_bars(bars: Bars, tf: str, now: float | None = None) -> Bars:
    """`bars` without the last one while it is still forming: the institutional method enters at a bar's close."""
    now = time.time() if now is None else now
    if len(bars) and int(bars.time[-1]) + TF_SECONDS.get(tf, 3600) > now:
        return Bars(bars.time[:-1], bars.open[:-1], bars.high[:-1], bars.low[:-1], bars.close[:-1], bars.volume[:-1],
                    bars.fetched_at)
    return bars


def _setting_of(p: Params, facts: dict | None) -> Params:
    """The institutional setting a journal row was opened with (its own break-even mode and TP1 multiple)."""
    if not facts:
        return p
    return replace(p, breakeven=facts.get("breakeven", p.breakeven), min_rr=float(facts.get("minRr", p.min_rr)),
                   killzone=bool(facts.get("killzone", p.killzone)), strategy=facts.get("strategy", p.strategy))


def track(inst: instruments.Instrument, tf: str, bars: Bars) -> int:
    """Record / advance live signals of one asset & timeframe. Returns the number of rows written.

    A signal is "qualified" when, at the moment it appears, the active parameters of this pair have proven an
    edge out of sample (see `evidence`); other signals are still recorded as shadow trades for learning.
    Institutional pairs read closed bars only, and a trade already closed when it is first seen is history (the
    backtest), not a live trade.
    """
    now = int(time.time())
    method = method_of(inst.symbol, tf)
    if method in ("institutional", "ai"):  # their setups are read on finished candles only
        bars = closed_bars(bars, tf, now)
        if len(bars) < MIN_BARS[method]:
            return 0
    _, version, p = active(inst.symbol, tf, method)
    ev = evidence(inst.symbol, tf, method)
    qualified_now = 1 if ev["qualified"] else 0
    quality_now = ev["winRateLow"] if ev["qualified"] else 0.0  # precision modes compare this, stamped before the outcome
    sigs = signals(bars, p, None, htf_alignment(inst, tf, bars), one_position=False, symbol=inst.symbol)
    news = newsctx.score(inst.symbol)
    tf_sec = TF_SECONDS.get(tf, 3600)
    index_of = {int(t): i for i, t in enumerate(bars.time)}
    written = 0
    insert = (f"INSERT OR REPLACE INTO signals ({', '.join(SIGNAL_COLUMNS)}) VALUES "
              f"({', '.join(':' + c for c in SIGNAL_COLUMNS)})")
    long = None
    if method == "institutional":  # a running trade whose signal bar left these bars is advanced on the long history
        with _db_lock:
            running = [t for (t,) in _db(method).execute(
                "SELECT created_t FROM signals WHERE symbol=? AND tf=? AND status='open'", (inst.symbol, tf))]
        if any(t not in index_of for t in running):
            long = history(inst, tf)  # outside the lock: it may download
            long = closed_bars(long, tf, now) if long is not None else None
    with _db_lock:
        db = _db(method)
        since = _since(inst.symbol, tf, now, method)
        # recent rows, every row still waiting or running (the rule has no time exit, a trade can outlive the bars
        # at hand) and every position that was still held when these bars begin
        existing = {row[0]: row for row in db.execute(
            "SELECT id, status, first_seen, version, direction, entry, stop, target, created_t, qualified, quality, manage, align, news, "
            "tp1, origin, ext, opened_t, closed_t, tp1_t, kind, inst "
            "FROM signals "
            "WHERE symbol=? AND tf=? AND (created_t >= ? OR status IN ('pending', 'open') OR closed_t >= ?)",
            (inst.symbol, tf, since - tf_sec * (p.expiry + max(p.hold, 0)), int(bars.time[0])))}
        if method == "institutional":  # a trade opened under an older setting runs on with that setting's rules: the
            # active setting's twin of it (same bar and side, e.g. another break-even mode) is not a second trade
            twins = {row[0] for row in existing.values() if row[3] != version and row[1] == "open"}
            sigs = [x for x in sigs if _sid(inst.symbol, tf, x, int(bars.time[x.created])) not in twins]
        regenerated = {_sid(inst.symbol, tf, x, int(bars.time[x.created])) for x in sigs}
        # Rows the active setting does not regenerate keep their stored levels and are advanced on their own:
        # signals of an older setting version from their bar, running trades whose bar has left the window from
        # where they stand (resumed). With the positions already taken (closed rows are facts) they share the
        # one-position rule with the active setting.
        olds, resumed, held = [], [], []
        bar = lambda t: int(np.searchsorted(bars.time, t))  # noqa: E731
        for (sid, status, first_seen, ver, direction, entry, stop, target, created_t, _q, _quality, manage, _a, _n,
             tp1, origin, ext, opened_t, closed_t, tp1_t, kind, inst_json) in existing.values():
            if ver == version and sid in regenerated:
                continue
            if method == "institutional" and status == "open":
                facts = json.loads(inst_json) if inst_json else None
                row = {"direction": direction, "kind": kind, "entry": entry, "stop": stop, "tp1": tp1, "target": target,
                       "inst": facts}
                q = _setting_of(p, facts)
                if facts and created_t in index_of:
                    run = institutional.resume(inst.symbol, bars, inst_trade(row, index_of[created_t]), q.min_rr, q.breakeven)
                    olds.append((sid, status, first_seen, ver, created_t, inst_signal(run, q, inst.symbol)))
                    continue
                k = int(np.searchsorted(long.time, created_t)) if long is not None else -1
                if facts and long is not None and k < len(long) and int(long.time[k]) == created_t:
                    run = institutional.resume(inst.symbol, long, inst_trade(row, k), q.min_rr, q.breakeven)
                    at = lambda i: int(long.time[i]) if i is not None else None  # noqa: E731
                    x = inst_signal(run, q, inst.symbol)
                    if x.status != "open":
                        db.execute("UPDATE signals SET status=?, closed_t=?, exit=?, r=?, reason=?, tp1_t=?, be_t=?, updated=? "
                                   "WHERE id=?", (x.status, at(x.closed), x.exit, x.r, x.reason, at(x.tp1_hit), at(x.be_hit), now, sid))
                        written += 1
                    else:
                        held.append((-1, math.inf))
                else:  # its bars are gone: the outcome cannot be computed, so it is not counted
                    db.execute("UPDATE signals SET status='cancelled', closed_t=?, reason=?, updated=? WHERE id=?",
                               (created_t, "candle trade ini tidak lagi tersedia: hasilnya tidak bisa dihitung", now, sid))
                    written += 1
                continue
            if status in ("pending", "open") and created_t in index_of:
                x = simulate(bars, Signal(
                    direction, "", "", index_of[created_t], entry, stop, target, manage=manage or "none", tp1=tp1,
                    origin=origin if tp1 is not None else None, ext=ext if tp1 is not None and origin is not None else None),
                    set(), p.expiry, p.hold)
                if method == "ai":
                    ai_net(x, ai_fee(inst.symbol, entry))
                olds.append((sid, status, first_seen, ver, created_t, x))
            elif method == "ai" and status == "open" and opened_t is not None:
                # its signal bar left these bars: run it on to its time limit (closed there at market) after costs
                start = bar(opened_t + 1)
                last_bar = bar(opened_t + tf_sec * p.hold)
                run = Signal(direction, "", "", -1, entry, stop, target, status="open", opened=-1)
                advance(bars, run, start, min(len(bars), last_bar + 1))
                if run.status == "open" and last_bar < len(bars):
                    rest = float((bars.close[last_bar] - entry) * direction / max(abs(entry - stop), 1e-12))
                    run.status, run.closed, run.exit, run.r = "timeout", last_bar, float(bars.close[last_bar]), rest
                    run.reason = "batas waktu, ditutup di harga pasar"
                ai_net(run, ai_fee(inst.symbol, entry))
                resumed.append((sid, status, run))
                held.append((-1, run.closed if run.closed is not None else math.inf))
            elif status == "open" and opened_t is not None:
                start = bar(max(opened_t, tp1_t or 0) + 1)  # first bar after the fill / TP1 already processed
                run = Signal(direction, "", "", -1, entry, stop, target, status="open", manage=manage or "none", tp1=tp1,
                             opened=-1, tp1_hit=start - 1 if tp1_t is not None else None)
                advance(bars, run, start, len(bars))
                resumed.append((sid, status, run))  # (SMC: no time limit)
                held.append((-1, run.closed if run.closed is not None else math.inf))
            elif status == "pending" and int(bars.time[-1]) > created_t + tf_sec * p.expiry:
                db.execute("UPDATE signals SET status='cancelled', closed_t=?, reason=?, updated=? WHERE id=?",
                           (created_t + tf_sec * p.expiry, "kedaluwarsa tanpa entry", now, sid))
                written += 1
            elif opened_t is not None and status in CLOSED:
                held.append((bar(opened_t), bar(closed_t) if closed_t is not None else math.inf))
        one_at_a_time(sigs + [o[-1] for o in olds], held)
        for s in sigs:
            created_t = int(bars.time[s.created])
            if created_t + tf_sec < since:
                continue  # before tracking started: history (covered by the backtest), not a live signal
            sid = _sid(inst.symbol, tf, s, created_t)
            old = existing.get(sid)
            if old and old[1] in CLOSED + ("cancelled",):
                continue  # closed rows are frozen
            if method == "institutional" and old is None and s.status != "open":
                continue  # first seen after it ended: history, not a live trade
            row = _row(inst, tf, version, s, bars, created_t, old[2] if old else now, p, tf_sec)
            row["qualified"] = old[9] if old and old[9] is not None else qualified_now  # decided once, when it appears
            row["quality"] = old[10] if old and old[10] is not None else quality_now
            if old and old[11]:
                row["manage"] = old[11]
            # context stamped once, when the signal appears: higher-timeframe alignment and the news agreement
            row["align"] = old[12] if old and old[12] is not None else s.align
            row["news"] = old[13] if old and old[13] is not None else (round(news["score"] * s.direction, 3) if news else None)
            db.execute(insert, {**row, "id": sid, "ict": json.dumps(row["ict"]),
                                "inst": json.dumps(row["inst"]) if row["inst"] is not None else None})
            written += 1
        for sid, status, first_seen, ver, created_t, s in olds:
            if s.status != status or s.tp1_hit is not None or s.be_hit is not None:
                row = _row(inst, tf, ver, s, bars, created_t, first_seen, p, tf_sec)
                db.execute("UPDATE signals SET status=?, opened_t=?, closed_t=?, exit=?, r=?, reason=?, tp1_t=?, be_t=?, updated=? "
                           "WHERE id=?", (row["status"], row["opened_t"], row["closed_t"], row["exit"], row["r"], row["reason"],
                                          row["tp1_t"], row["be_t"], now, sid))
                written += 1
        at = lambda i: int(bars.time[i]) if i is not None and 0 <= i < len(bars) else None  # noqa: E731
        for sid, status, run in resumed:  # only what happened after the bars it was last advanced on
            if run.status != status or run.tp1_hit is not None:
                db.execute("UPDATE signals SET status=?, closed_t=?, exit=?, r=?, reason=?, tp1_t=COALESCE(?, tp1_t), updated=? "
                           "WHERE id=?", (run.status, at(run.closed), run.exit, run.r, run.reason or "",
                                          at(run.tp1_hit), now, sid))
                written += 1
        db.commit()
    if method == "ai" and written:
        _ai_live["at"] = 0.0  # the live guard reads the new rows
    return written


def _row(inst, tf, version, s: Signal, bars: Bars, created_t, first_seen, p: Params, tf_sec) -> dict:
    t = lambda i: int(bars.time[i]) if i is not None and i < len(bars.time) else None  # noqa: E731
    return {"symbol": inst.symbol, "market": inst.market, "tf": tf, "version": version, "direction": s.direction,
            "kind": s.kind, "scope": s.scope, "created_t": created_t, "first_seen": first_seen, "entry": s.entry,
            "stop": s.stop, "target": s.target, "expiry_t": created_t + tf_sec * p.expiry, "status": s.status,
            "opened_t": t(s.opened), "closed_t": t(s.closed), "exit": s.exit, "r": s.r, "reason": s.reason, "tp1_t": t(s.tp1_hit),
            "updated": int(time.time()), "manage": s.manage, "align": s.align, "tp1": s.tp1, "origin": s.origin, "ext": s.ext,
            "zone_top": s.zone_top, "zone_bottom": s.zone_bottom, "ict": s.ict, "fromT": t(s.pivot), "level": s.level,
            "pattern": pattern_json(s, bars.time), "be_t": t(s.be_hit), "inst": s.inst}


def _save_params(symbol: str, tf: str, params: dict, report: dict, now: int, method: str = "smc") -> int:
    row = _db(method).execute("SELECT MAX(version) FROM params WHERE symbol=? AND tf=?", (symbol, tf)).fetchone()
    version = (row[0] or 0) + 1
    _db(method).execute("INSERT INTO params VALUES (?,?,?,?,?,?)", (symbol, tf, version, json.dumps(params, sort_keys=True),
                                                                   json.dumps(report), now))
    return version


def _log_upgrade(symbol, tf, old_version, new_version, before, after, params, now, method: str = "smc") -> None:
    _db(method).execute("INSERT INTO upgrades(symbol, tf, from_version, to_version, before, after, params, created) "
                  "VALUES (?,?,?,?,?,?,?,?)", (symbol, tf, old_version, new_version, json.dumps(before), json.dumps(after),
                                               json.dumps(params, sort_keys=True), now))


def _record_patterns(inst: instruments.Instrument, tf: str, bars: Bars, p: Params, version: int,
                     align: np.ndarray | None, method: str = "smc") -> int:
    """Store the closed trades of setting `p` on `bars` in the trade dictionary (replacing that window only)."""
    sigs = signals(bars, p, None, align, symbol=inst.symbol)
    split_t = bars.time[0] + (bars.time[-1] - bars.time[0]) * SPLIT
    now = int(time.time())
    rows = [(inst.symbol, inst.market, tf, int(bars.time[s.created]), s.direction, s.kind, s.scope, s.status, s.r,
             "oos" if bars.time[s.created] >= split_t else "is", s.align, version, now)
            for s in sigs if s.status in CLOSED]
    with _db_lock:
        db = _db(method)
        db.execute("DELETE FROM patterns WHERE symbol=? AND tf=? AND created_t>=?", (inst.symbol, tf, int(bars.time[0])))
        db.executemany("INSERT OR REPLACE INTO patterns VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)", rows)
        db.commit()
    return len(rows)


def search_level(symbol: str, tf: str, method: str | None = None) -> int:
    method = method_of(symbol, tf, method)
    with _db_lock:
        row = _db(method).execute("SELECT level FROM tracking WHERE symbol=? AND tf=?", (symbol, tf)).fetchone()
    return int(row[0] or 0) if row else 0


def at_goal(ev: dict) -> bool:
    return bool(ev.get("qualified")) and (ev.get("winRate") or 0) >= GOAL_WIN_RATE


def tune_pair(inst: instruments.Instrument, tf: str, bars: Bars, align: np.ndarray | None = None,
              level: int | None = None, method: str | None = None) -> dict | None:
    """Give an asset its own parameters only when they beat its inherited ones (group / default) out of sample;
    drop an own setting that the inherited one now beats. Every evaluation is kept for the accuracy board, and the
    active setting's trades go to the trade dictionary.

    The SMC setting is never final: while a core pair stays below the goal and this round found nothing better, its
    next search is wider (`search_level`, up to MAX_LEVEL); a better setting still has to pass the same out-of-sample
    test, so a wider search cannot buy a win rate by fitting noise. `method`: the strategy whose setting is tuned
    (default: the one the pair uses)."""
    method = method_of(inst.symbol, tf, method)
    level = search_level(inst.symbol, tf, method) if level is None else max(0, min(MAX_LEVEL, level))
    source, version, current = active(inst.symbol, tf, method)
    best, best_report, current_report = tune(bars, tf, current, align, level, inst.symbol)
    now = int(time.time())
    upgrade = None
    with _db_lock:
        db = _db(method)
        if best != current:
            new_version = _save_params(inst.symbol, tf, asdict(best), best_report, now, method)
            _params[method][(inst.symbol, tf)] = (new_version, best, best_report)
            upgrade = {"symbol": inst.symbol, "tf": tf, "from": version, "to": new_version, "before": current_report["outOfSample"],
                       "after": best_report["outOfSample"], "params": asdict(best), "inherited": source != "asset",
                       "method": method}
            _log_upgrade(inst.symbol, tf, version, new_version, upgrade["before"], upgrade["after"], asdict(best), now, method)
            report = best_report
        else:
            report = current_report
            group = _groups[method].get((inst.market, tf))
            if source == "asset" and group:
                inherited = walk_forward(bars, group[1], None, align, inst.symbol)
                if _score(inherited["outOfSample"], MIN_OOS_TRADES) > _score(current_report["outOfSample"], MIN_OOS_TRADES) + MIN_IMPROVEMENT:
                    _save_params(inst.symbol, tf, {"inherit": True}, inherited, now, method)
                    _params[method].pop((inst.symbol, tf), None)
                    report = inherited
        report = {**report, "basis": basis_of(method), "bars": len(bars)}
        _evals[method][(inst.symbol, tf)] = report
        db.execute("UPDATE tracking SET last_tuned=?, report=? WHERE symbol=? AND tf=?",
                   (now, json.dumps(report), inst.symbol, tf))
        db.commit()
    _, now_version, now_params = active(inst.symbol, tf, method)
    _record_patterns(inst, tf, bars, now_params, now_version, align, method)
    if getattr(inst, "core", False) and not upgrade and not at_goal(evidence(inst.symbol, tf, method)) and level < MAX_LEVEL:
        with _db_lock:  # still short of the goal and nothing better at this width: search wider next time
            _db(method).execute("UPDATE tracking SET level=? WHERE symbol=? AND tf=?", (level + 1, inst.symbol, tf))
            _db(method).commit()
    if upgrade:
        log.info("%s upgrade %s %s v%d→v%d: OOS win %.0f%% → %.0f%%", method.upper(), inst.symbol, tf, version, upgrade["to"],
                 100 * (upgrade["before"]["winRate"] or 0), 100 * (upgrade["after"]["winRate"] or 0))
    return upgrade


def train_group(market: str, tf: str, pairs: list[tuple[str, Bars]], method: str = "smc") -> dict | None:
    """Learn the shared parameters of one market & timeframe from all its assets (see `tune_group`); `method`: the
    strategy whose group setting is learned (its pairs must all use it)."""
    key = _group_key(market)
    current_entry = _groups[method].get((market, tf))
    current = current_entry[1] if current_entry else default_for(method, tf)
    best, best_report, current_report = tune_group(pairs, tf, current)
    now = int(time.time())
    with _db_lock:
        db = _db(method)
        version = current_entry[0] if current_entry else 0
        if best != current or current_entry is None:
            report = best_report if best != current else current_report
            new_version = _save_params(key, tf, asdict(best), report, now, method)
            _groups[method][(market, tf)] = (new_version, best, report)
            if best != current:
                _log_upgrade(key, tf, version, new_version, current_report["test"], best_report["test"], asdict(best), now, method)
        else:
            _groups[method][(market, tf)] = (version, current, current_report)
            db.execute("UPDATE params SET report=? WHERE symbol=? AND tf=? AND version=?", (json.dumps(current_report), key, tf, version))
        if db.execute("SELECT 1 FROM tracking WHERE symbol=? AND tf=?", (key, tf)).fetchone() is None:
            db.execute("INSERT INTO tracking(symbol, tf, since, last_tuned) VALUES (?,?,?,0)", (key, tf, now))
        db.execute("UPDATE tracking SET last_tuned=? WHERE symbol=? AND tf=?", (now, key, tf))
        db.commit()
    if best != current:
        log.info("%s group upgrade %s %s: test win %.0f%% → %.0f%% (%d assets)", method.upper(), market, tf,
                 100 * (current_report["test"]["winRate"] or 0), 100 * (best_report["test"]["winRate"] or 0), len(pairs))
    return _groups[method][(market, tf)][2]


# ------------------------------------------------------------------ queries (API)


def _live_rows(where: str = "", args: tuple = (), method: str = "smc") -> list[dict]:
    """Journal rows of one strategy."""
    with _db_lock:
        rows = _db(method).execute(f"SELECT {', '.join(SIGNAL_COLUMNS)} FROM signals {where}", args).fetchall()
    out = [dict(zip(SIGNAL_COLUMNS, r)) for r in rows]
    for row in out:
        row["ict"] = json.loads(row["ict"]) if row["ict"] else {}
        row["inst"] = json.loads(row["inst"]) if row["inst"] else None
        row["method"] = method
    return out


def _in_use(symbol: str, tf: str, method: str) -> bool:
    """Whether `method` is the strategy pair (symbol, tf) uses now; a group key "@market" counts for a strategy in
    use on that timeframe."""
    if symbol.startswith("@"):
        if strategy.current() == "ai":
            return method == "ai"
        return method == "smc" or (method == "institutional" and strategy.current() == "institutional"
                                   and tf == strategy.INSTITUTIONAL_TF)
    return strategy.method_for(symbol, tf) == method


def _rows_in_use() -> list[dict]:
    """Journal rows of every pair under the strategy it uses now (the other strategy's rows are kept, not shown)."""
    return [r for m in METHODS for r in _live_rows(method=m) if _in_use(r["symbol"], r["tf"], m)]


def _all_db(sql: str, args: tuple = ()) -> list[tuple[str, tuple]]:
    """(method, row) of a query run on every strategy's database."""
    with _db_lock:
        return [(m, row) for m in METHODS for row in _db(m).execute(sql, args).fetchall()]


def _live_metrics(rows: list[dict]) -> dict:
    closed = [r for r in rows if r["status"] in CLOSED]
    wins = sum(1 for r in closed if (r["r"] or 0) > 0)
    rs = [r["r"] or 0.0 for r in closed]
    gw, gl = sum(x for x in rs if x > 0), -sum(x for x in rs if x < 0)
    flat = sum(1 for x in rs if x == 0)
    return {"signals": len(rows), "trades": len(closed), "wins": wins, "losses": len(closed) - wins - flat, "breakevens": flat,
            "pending": sum(1 for r in rows if r["status"] == "pending"), "open": sum(1 for r in rows if r["status"] == "open"),
            "cancelled": sum(1 for r in rows if r["status"] == "cancelled"),
            "winRate": round(wins / len(closed), 4) if closed else None,
            "winRateLow": round(wilson_low(wins, len(closed)), 4) if closed else None,
            "expectancyR": round(float(np.mean(rs)), 3) if rs else None, "totalR": round(float(sum(rs)), 2),
            "profitFactor": round(gw / gl, 2) if gl else (None if not gw else 99.0)}


def _sum(parts: list[dict]) -> dict:
    trades = sum(m.get("trades", 0) or 0 for m in parts)
    wins = sum(m.get("wins", 0) or 0 for m in parts)
    total_r = sum(m.get("totalR", 0) or 0 for m in parts)
    return {"pairs": len(parts), "trades": trades, "wins": wins, "winRate": round(wins / trades, 4) if trades else None,
            "winRateLow": round(wilson_low(wins, trades), 4) if trades else None,
            "expectancyR": round(total_r / trades, 3) if trades else None}


# ------------------------------------------------------------------ multi-timeframe evidence (trade dictionary)

TF_WEIGHT = {"5m": 1.0, "15m": 1.0, "1h": 1.5, "4h": 2.0, "1d": 2.5, "1w": 3.0}
EXPERT = {"key": "expert", "label": "EXPERT", "mtf": True}


def _rows_metrics(rows: list[tuple]) -> dict:
    """rows: (r, ...) of closed trades."""
    rs = [float(r[0] or 0) for r in rows]
    wins = sum(1 for x in rs if x > 0)
    n = len(rs)
    return {"trades": n, "wins": wins, "winRate": round(wins / n, 4) if n else None,
            "winRateLow": round(wilson_low(wins, n), 4) if n else None,
            "expectancyR": round(sum(rs) / n, 3) if n else None, "totalR": round(sum(rs), 2)}


def _bucket(align) -> str:
    if align is None:
        return "unknown"
    return "aligned" if align >= MTF_ALIGNED else "against" if align <= -MTF_ALIGNED else "mixed"


def mtf_stats(symbol: str | None = None) -> dict:
    """Out-of-sample trades of the dictionary by higher-timeframe alignment: how much more often trades win when the
    two higher timeframes agree (the multi-timeframe percentage), overall and per timeframe."""
    where, args = "WHERE sample='oos'", ()
    if symbol:
        where, args = where + " AND symbol=?", (symbol,)
    rows = [(r, align, tf) for m, (r, align, tf, sym) in _all_db(f"SELECT r, align, tf, symbol FROM patterns {where}", args)
            if _in_use(sym, tf, m)]
    buckets: dict[str, list] = {}
    per_tf: dict[str, dict[str, list]] = {}
    for r, align, tf in rows:
        b = _bucket(align)
        buckets.setdefault(b, []).append((r,))
        per_tf.setdefault(tf, {}).setdefault(b, []).append((r,))
    return {"all": _rows_metrics([(r,) for r, _, _ in rows]),
            "buckets": {b: _rows_metrics(v) for b, v in buckets.items()},
            "tfs": {tf: {b: _rows_metrics(v) for b, v in bs.items()} for tf, bs in sorted(per_tf.items(), key=lambda kv: TF_ORDER.index(kv[0]) if kv[0] in TF_ORDER else 99)}}


def _expert_backtest(qualified: set[tuple[str, str]]) -> dict:
    rows = [row for m, row in _all_db("SELECT r, symbol, tf FROM patterns WHERE sample='oos' AND align>=?", (MTF_ALIGNED,))
            if _in_use(row[1], row[2], m)]
    keep = [row for row in rows if (row[1], row[2]) in qualified]
    return {**_rows_metrics(keep), "pairs": len({(row[1], row[2]) for row in keep})}


def consensus(inst: instruments.Instrument) -> dict:
    """Direction across the trained timeframes right now: each timeframe's swing trend (its active pivot lengths),
    weighted by timeframe (weekly 3 … 5-minute 1). Signals stay per timeframe; this shows which side dominates."""
    tfs, up, down = [], 0.0, 0.0
    for tf in CORE_TFS:
        try:
            bars = market_data.cached(inst, tf) or market_data.load(inst, tf)
        except Exception:  # a timeframe without data must not hide the others
            continue
        if bars is None or len(bars) < 60:
            continue
        _, _, p = active(inst.symbol, tf, "smc")  # the swing trend of the SMC structure, whichever strategy trades
        r = smc.analyze(bars.open, bars.high, bars.low, bars.close, p.swing, p.internal)
        trend, w = int(r.swing.trend), TF_WEIGHT.get(tf, 1.0)
        up += w if trend > 0 else 0.0
        down += w if trend < 0 else 0.0
        tfs.append({"tf": tf, "trend": trend, "internal": int(r.internal.trend), "weight": w})
    total = up + down
    share = up / total if total else 0.5
    return {"up": round(100 * share) if total else None, "down": round(100 * (1 - share)) if total else None,
            "dominant": "naik" if total and share >= 0.6 else "turun" if total and share <= 0.4 else "netral", "tfs": tfs}


def summary() -> dict:
    """The AI TRAINING page: every pair under the strategy it uses now (strategy.py); the other strategy's records
    stay stored for when it is chosen again."""
    rows = _rows_in_use()
    with _db_lock:
        for m in METHODS:
            _db(m)
        evals = {k: rep for m in METHODS for k, rep in _evals[m].items() if _in_use(k[0], k[1], m)}
        methods = {k: m for m in METHODS for k in _evals[m] if _in_use(k[0], k[1], m)}
        groups = [(m, k, v) for m in METHODS for k, v in _groups[m].items() if _in_use("@" + k[0], k[1], m)]
    ups = sorted(((m, row) for m, row in _all_db(
        "SELECT symbol, tf, from_version, to_version, before, after, params, created FROM upgrades ORDER BY id DESC LIMIT 40")
        if _in_use(row[0], row[1], m)), key=lambda x: x[1][7] or 0, reverse=True)[:40]
    tracking = [(m, row) for m, row in _all_db("SELECT symbol, tf, last_tuned, level FROM tracking") if _in_use(row[0], row[1], m)]
    tuned = sum(1 for _, (sym, _, last, _) in tracking if not sym.startswith("@") and (last or 0) > 0)
    tracked = sum(1 for _, (sym, *_) in tracking if not sym.startswith("@"))
    upgrades_total = sum(1 for m, (sym, tf) in _all_db("SELECT symbol, tf FROM upgrades") if _in_use(sym, tf, m))
    levels = {(sym, tf): lv or 0 for _, (sym, tf, _, lv) in tracking}
    closed = sorted((r for r in rows if r["status"] in CLOSED and r["qualified"]), key=lambda r: r["closed_t"] or 0)
    equity, total = [], 0.0
    for r in closed:
        total += r["r"] or 0
        equity.append([r["closed_t"], round(total, 2)])
    board, by_source, by_market, qualified_oos = [], {}, {}, []
    by_mode: dict[str, list] = {key: [] for key, _, _ in PRECISION_MODES}
    rows_by_pair: dict[tuple[str, str], list] = {}
    for r in rows:
        rows_by_pair.setdefault((r["symbol"], r["tf"]), []).append(r)
    for (symbol, tf), rep in evals.items():
        ev = evidence(symbol, tf, methods[(symbol, tf)])
        oos = (rep or {}).get("outOfSample") or {}
        market = _market_of(symbol)
        by_source.setdefault(ev["source"], []).append(oos)
        by_market.setdefault(market, {"all": [], "qualified": []})["all"].append(oos)
        if ev["qualified"]:
            qualified_oos.append(oos)
            by_market[market]["qualified"].append(oos)
            for key, _, low in PRECISION_MODES:
                if (ev["winRateLow"] or 0) >= low:
                    by_mode[key].append(oos)
        source, version, _ = active(symbol, tf, methods[(symbol, tf)])
        board.append({"symbol": symbol, "tf": tf, "market": market, "version": version, "source": source, "level": levels.get((symbol, tf), 0),
                      "method": methods[(symbol, tf)],
                      "qualified": ev["qualified"], "evidence": ev, "backtest": oos,
                      "live": _live_metrics([r for r in rows_by_pair.get((symbol, tf), []) if r["qualified"]])})
    board.sort(key=lambda b: (b["qualified"], b["evidence"].get("winRateLow") or 0, b["backtest"].get("trades") or 0), reverse=True)
    live_q = [r for r in rows if r["qualified"]]
    markets = sorted({r["market"] for r in rows} | set(by_market))
    return {
        "generatedAt": int(time.time()), "target": TARGET_WIN_RATE, "goal": GOAL_WIN_RATE, "qualifyLow": QUALIFY_LOW,
        "live": _live_metrics(live_q), "liveAll": _live_metrics(rows),
        "backtest": _sum(qualified_oos), "backtestAll": _sum([(r or {}).get("outOfSample") or {} for r in evals.values()]),
        "sources": {k: _sum(v) for k, v in by_source.items()},
        "modes": [{"key": key, "label": label, "low": low, "backtest": _sum(by_mode[key]),
                   "live": _live_metrics([r for r in rows if r["qualified"] and (r["quality"] is None and low <= QUALIFY_LOW
                                                                                 or (r["quality"] or 0) >= low)])}
                  for key, label, low in PRECISION_MODES]
                 + [{**EXPERT, "low": QUALIFY_LOW,
                     "backtest": _expert_backtest({(b["symbol"], b["tf"]) for b in board if b["qualified"]}),
                     "live": _live_metrics([r for r in rows if r["qualified"] and (r["align"] or -1) >= MTF_ALIGNED])}],
        "mtf": mtf_stats(),
        "lab": lab_status(),
        "markets": {m: {"live": _live_metrics([r for r in rows if r["market"] == m and r["qualified"]]),
                        "liveAll": _live_metrics([r for r in rows if r["market"] == m]),
                        "backtest": _sum(by_market.get(m, {}).get("qualified", [])),
                        "backtestAll": _sum(by_market.get(m, {}).get("all", []))} for m in markets},
        "groups": [{"market": mk, "tf": tf, "version": v, "params": asdict(p), "test": rep.get("test"), "valid": rep.get("valid"),
                    "train": rep.get("train"), "pairs": rep.get("pairs"), "method": m}
                   for m, (mk, tf), (v, p, rep) in sorted(groups, key=lambda g: (g[1], g[0]))],
        "equity": equity[-500:], "tracked": tracked, "tuned": tuned, "upgradesTotal": upgrades_total,
        "qualifiedPairs": sum(1 for b in board if b["qualified"]), "evaluatedPairs": len(board),
        "upgrades": [{"symbol": s, "tf": tf, "from": a, "to": b, "before": json.loads(be), "after": json.loads(af),
                      "params": json.loads(pa), "created": cr, "method": m} for m, (s, tf, a, b, be, af, pa, cr) in ups],
        "strategy": strategy.status(),
        "leaderboard": board[:400],
        "recent": sorted(rows, key=lambda r: r["updated"] or 0, reverse=True)[:80],
        "activity": _activity([r for r in rows if r["status"] != "cancelled"]),
        "progress": dict(_progress),
    }


def asset(symbol: str, tf: str) -> dict:
    inst = instruments.resolve(symbol)
    method = method_of(inst.symbol, tf)
    source, version, p = active(inst.symbol, tf, method)
    rows = sorted(_live_rows("WHERE symbol=? AND tf=?", (inst.symbol, tf), method), key=lambda r: r["created_t"], reverse=True)
    bars = market_data.cached(inst, tf)
    if bars is not None and method in ("institutional", "ai"):
        bars = closed_bars(bars, tf)
    recent: list[dict] = []
    if bars is not None and len(bars) > MIN_BARS[method]:
        tf_sec = TF_SECONDS.get(tf, 3600)
        for s in signals(bars, p, None, htf_alignment(inst, tf, bars), symbol=inst.symbol)[-5:][::-1]:
            created_t = int(bars.time[s.created])
            recent.append(_row(inst, tf, version, s, bars, created_t, None, p, tf_sec))
    with _db_lock:
        ups = _db(method).execute("SELECT from_version, to_version, before, after, created FROM upgrades WHERE symbol=? AND tf=? "
                                  "ORDER BY id DESC LIMIT 10", (inst.symbol, tf)).fetchall()
    ev = evidence(inst.symbol, tf, method)
    return {"symbol": inst.symbol, "tf": tf, "version": version, "source": source, "params": asdict(p), "method": method,
            "strategy": strategy.current(), "covered": strategy.covers(inst.symbol),
            "backtest": _evals[method].get((inst.symbol, tf)) or {}, "evidence": ev,
            "live": _live_metrics([r for r in rows if r["qualified"]]), "liveAll": _live_metrics(rows),
            "journal": rows[:30], "latest": recent, "cancelRules": cancel_rules(p, tf),
            "upgrades": [{"from": a, "to": b, "before": json.loads(be), "after": json.loads(af), "created": c}
                         for a, b, be, af, c in ups],
            "target": TARGET_WIN_RATE, "goal": GOAL_WIN_RATE,
            "modes": [{"key": key, "label": label, "low": low} for key, label, low in PRECISION_MODES] + [{**EXPERT, "low": QUALIFY_LOW}],
            "consensus": consensus(inst), "mtf": mtf_stats(inst.symbol), "news": newsctx.score(inst.symbol),
            "trigger1m": _safe(lambda: candles.trigger(inst)), "calendar": _safe(lambda: fundamental.upcoming_for(inst, _fundamentals()))}


def _fundamentals() -> dict | None:
    from . import outlook  # imported here: outlook → analysis → training would otherwise be an import cycle

    return outlook.fundamentals()


def _safe(fn):
    """Optional context (1-minute trigger, calendar): missing data must not fail the PLAN card."""
    try:
        return fn()
    except Exception as exc:
        log.debug("optional context unavailable: %s", exc)
        return None


def contract(inst: instruments.Instrument) -> dict:
    """instruments.contract_spec with, for a cross, the latest rate from the quote to the account currency (from
    daily bars; None when unavailable — the app then shows money in the quote currency)."""
    spec = instruments.contract_spec(inst)
    if spec["convert"] == "cross":
        spec["rate"] = _rate(spec["quote"], spec["account"])
    return spec


def _rate(quote: str, account: str) -> float | None:
    for pair, invert in ((f"{quote}{account}", False), (f"{account}{quote}", True)):
        found = instruments.find(pair)
        if found is None:
            continue
        try:
            b = market_data.cached(found, "1d") or market_data.load(found, "1d")
        except Exception:  # noqa: BLE001 — no rate: money stays in the quote currency
            continue
        if b is not None and len(b) and float(b.close[-1]) > 0:
            last = float(b.close[-1])
            return 1.0 / last if invert else last
    return None


def chart(symbol: str, tf: str, bars_wanted: int | None = None, method: str = "smc", take: str = "both",
          entry: str = "retest") -> dict:
    """Live training chart of one pair: the bars the tuner learns from (long history with a fresh tail), the
    structure the active setting sees, and its virtual trades — the journal's live rows replacing their
    re-simulated twins. Times are bar opens (UTC seconds). method "pattern": the chart-pattern trades of
    pattern_params on the same bars (the live journal and the learned settings belong to the SMC mode). method
    "institutional": the new strategy's trades with its own learned setting and journal (closed bars only)."""
    inst = instruments.resolve(symbol)
    if method == "institutional":
        if not strategy.covers(inst.symbol) or tf != strategy.INSTITUTIONAL_TF:
            raise LabInvalid(f"Strategi institusional hanya untuk 28 pair forex, emas dan perak di timeframe 15M "
                             f"({inst.symbol} {tf.upper()} memakai SMC).")
        source, version, p = active(inst.symbol, tf, "institutional")
    elif method == "ai":
        source, version, p = active(inst.symbol, tf, "ai")
    elif method == "pattern":
        source, version, p = "pattern", 0, replace(pattern_params(tf), entry="close" if entry == "close" else "retest")
    else:
        method = "smc"
        source, version, p = active(inst.symbol, tf, "smc")
    if method not in ("institutional", "ai"):
        p = replace(p, take=take if take in ("tp1", "tp2") else "both")  # the targets the viewer chose
    bars = history(inst, tf, max(200, min(MAX_TRAIN_BARS, bars_wanted)) if bars_wanted else None)
    if bars is None or len(bars) < 50:
        bars = market_data.load(inst, tf)
    if method in ("institutional", "ai"):
        bars = closed_bars(bars, tf)
    tf_sec = TF_SECONDS.get(tf, 3600)
    t = bars.time
    t0, t1 = int(t[0]), int(t[-1])
    split_t = int(t0 + (t1 - t0) * (AI_SPLIT[1] if method == "ai" else SPLIT))  # the part the strategy was tested on
    r = None if method in ("institutional", "ai") else smc.analyze(bars.open, bars.high, bars.low, bars.close, p.swing, p.internal)
    store = method if method in ("institutional", "ai") else "smc"
    live = (_live_rows("WHERE symbol=? AND tf=? AND created_t >= ?", (inst.symbol, tf, t0), store)
            if method != "pattern" else [])
    replaced = {(row["created_t"], row["direction"]) for row in live}
    sigs = signals(bars, p, r, htf_alignment(inst, tf, bars, download=True), symbol=inst.symbol)
    trades = []
    for s in sigs:
        created_t = int(t[s.created])
        if (created_t, s.direction) not in replaced:
            trades.append({**_row(inst, tf, version, s, bars, created_t, None, p, tf_sec), "live": False,
                           "sample": "oos" if created_t >= split_t else "is"})
    trades += [{**row, "live": True, "sample": "live"} for row in live]
    trades.sort(key=lambda row: row["created_t"])
    word = {1: "bullish", -1: "bearish"}
    return {
        "instrument": inst.to_json(), "tf": tf, "symbol": inst.symbol, "version": version, "source": source,
        "params": asdict(p), "evidence": evidence(inst.symbol, tf, store) if method != "pattern" else {}, "method": p.method,
        "strategy": strategy.current(), "covered": strategy.covers(inst.symbol),
        "institutional": inst_report(sigs, split_t, t) if method == "institutional" else None,
        "modes": [{"key": key, "label": label, "low": low} for key, label, low in PRECISION_MODES],
        "split": split_t, "outOfSample": metrics([s for s in sigs if t[s.created] >= split_t]),
        "live": _live_metrics(live), "trades": trades, "grades": grade_metrics(sigs), "contract": contract(inst),
        "patternStats": pattern_metrics(sigs),
        "candles": [{"t": int(t[i]), "o": float(bars.open[i]), "h": float(bars.high[i]), "l": float(bars.low[i]),
                     "c": float(bars.close[i])} for i in range(len(bars))],
        "smc": {"breaks": [{"kind": b.kind, "direction": word[b.direction], "level": b.level, "scope": b.scope,
                            "fromT": int(t[b.pivot_index]), "toT": int(t[b.index])}
                           for st in ((r.swing, r.internal) if r is not None else ()) for b in st.breaks],
                "pivots": [], "orderBlocks": [], "fvgs": [], "equalLevels": [], "liquidity": {"above": [], "below": []}},
        "ema": {"ema50": [], "ema200": []}, "plan": None,
    }


def _repo_killzone(t_open: int) -> bool:
    """The repository's killzones (London 07:00–10:00, New York 12:00–15:00 UTC, the London 4 PM fix 15:30–16:30)."""
    at = datetime.fromtimestamp(int(t_open), ZoneInfo("UTC"))
    minute = at.hour * 60 + at.minute
    return any(a[0] * 60 + a[1] <= minute <= b[0] * 60 + b[1]
               for key, a, b, _ in institutional.SESSIONS if "Killzone" in key or "Fix" in key)


def _side_stats(sigs: list[Signal], bars: Bars, symbol: str, split_t: int, atr: np.ndarray, tf_sec: int) -> dict:
    """What one strategy did on the compared candles: its metrics (all and out of sample) and how its trades look on the
    chart — stop size, planned reward, waiting and holding time, frequency, direction and session of its entries."""
    t = bars.time
    pip = institutional.pip_size(symbol)
    filled = [s for s in sigs if s.opened is not None]
    closed = [s for s in filled if s.status in CLOSED]
    risk = [(s, abs(s.entry - s.stop)) for s in filled if abs(s.entry - s.stop) > 0]
    mean = lambda xs: round(float(np.mean(xs)), 2) if xs else None  # noqa: E731
    weeks = max(1e-9, (int(t[-1]) - int(t[0])) / (7 * 86400))

    def side(d):
        xs = [s for s in closed if s.direction == d]
        wins = sum(1 for s in xs if (s.r or 0) > 0)
        return {"trades": len(xs), "winRate": round(wins / len(xs), 4) if xs else None}
    atr_at = [float(atr[s.created]) for s, _ in risk if np.isfinite(atr[s.created]) and atr[s.created] > 0]
    return {
        "all": metrics(sigs), "outOfSample": metrics([s for s in sigs if t[s.created] >= split_t]),
        "signals": len(sigs), "filled": len(filled), "fillRate": round(len(filled) / len(sigs), 4) if sigs else None,
        "perWeek": round(len(filled) / weeks, 2),
        "slPips": mean([r / pip for _, r in risk]),
        "slAtr": mean([r / float(atr[s.created]) for s, r in risk if np.isfinite(atr[s.created]) and atr[s.created] > 0]),
        "atr": round(float(np.mean(atr_at)) / pip, 2) if atr_at else None,
        "rrTp1": mean([abs(s.tp1 - s.entry) / r for s, r in risk if s.tp1 is not None]),
        "rrTarget": mean([abs(s.target - s.entry) / r for s, r in risk]),
        "waitBars": mean([s.opened - s.created for s in filled]),
        "holdHours": mean([(s.closed - s.opened) * tf_sec / 3600 for s in closed if s.closed is not None]),
        "tp1Share": round(sum(1 for s in closed if s.tp1_hit is not None) / len(closed), 4) if closed else None,
        "killzoneShare": round(sum(1 for s in filled if _repo_killzone(int(t[s.opened]))) / len(filled), 4) if filled else None,
        "buy": side(1), "sell": side(-1),
        "statuses": {k: sum(1 for s in sigs if s.status == k) for k in ("win", "loss", "be", "timeout", "cancelled", "open", "pending")},
    }


def _meetings(a: list[Signal], b: list[Signal], last: int) -> tuple[dict, dict, dict]:
    """Where the two strategies held positions at the same time: each filled trade of one side meets the other side's
    trade that overlaps it longest (open from entry to exit; `last` = the final bar for a trade still running), in
    the same direction or the opposite one; a trade with no overlap is alone. Returns the summary and the meeting of
    each trade, keyed (signal bar, direction), for both sides."""
    span = lambda s: (s.opened, s.closed if s.closed is not None else last)  # noqa: E731
    fa = [s for s in a if s.opened is not None]
    fb = [s for s in b if s.opened is not None]

    def meet(xs, others):
        out = {}
        for s in xs:
            lo, hi = span(s)
            best = max(((min(hi, span(o)[1]) - max(lo, span(o)[0]), o) for o in others
                        if span(o)[0] <= hi and span(o)[1] >= lo), key=lambda x: x[0], default=None)
            if best is not None:
                out[(s.created, s.direction)] = ("same" if best[1].direction == s.direction else "opposite", best[1])
        return out
    met_a, met_b = meet(fa, fb), meet(fb, fa)
    won = lambda s: s.status in CLOSED and (s.r or 0) > 0  # noqa: E731

    def side(xs, met):
        kinds = [met.get((s.created, s.direction), ("alone",))[0] for s in xs]
        same = [s for s, k in zip(xs, kinds) if k == "same" and s.status in CLOSED]
        return {"same": kinds.count("same"), "opposite": kinds.count("opposite"), "alone": kinds.count("alone"),
                "sameWinRate": round(sum(1 for s in same if won(s)) / len(same), 4) if same else None,
                "sameClosed": len(same)}
    opposed = {(id(s), id(o)) for s in fa for o in fb
               if s.direction != o.direction and span(o)[0] <= span(s)[1] and span(o)[1] >= span(s)[0]}
    summary = {"smc": side(fa, met_a), "institutional": side(fb, met_b), "opposedPairs": len(opposed)}
    return summary, met_a, met_b


def _scalp_stats(inst: instruments.Instrument, m15: Bars) -> dict | None:
    """The repository's M1 scalper simulation (test_3_be_modes.py, break-even after TP1) on SHARX's last days of M1
    bars; None when the M1 / M5 bars cannot be loaded. flatShare: the M1 bars without a range (high = low), which the
    scalper cannot read (the free feed gives one price a minute for some majors)."""
    try:
        m1, m5 = history(inst, "1m"), history(inst, "5m")
    except EngineError:
        return None
    if m1 is None or m5 is None or len(m1) < 200:
        return None
    m1 = closed_bars(m1, "1m")
    trades = institutional.scalp_backtest(inst.symbol, m1, closed_bars(m5, "5m"), m15, "TP1_THEN_BE")
    closed = [x for x in trades if x.r is not None]
    rs = [x.r for x in closed]
    wins = sum(1 for x in rs if x > 0)
    gw, gl = sum(x for x in rs if x > 0), -sum(x for x in rs if x < 0)
    return {"trades": len(closed), "wins": wins, "winRate": round(wins / len(rs), 4) if rs else None,
            "expectancyR": round(float(np.mean(rs)), 3) if rs else None, "totalR": round(float(sum(rs)), 2),
            "profitFactor": round(gw / gl, 2) if gl else (None if not gw else 99.0),
            "from": int(m1.time[0]), "to": int(m1.time[-1]), "beMode": "TP1_THEN_BE",
            "flatShare": round(float(np.mean(m1.high - m1.low <= 0)), 4)}


COMPARED = ("smc", "institutional")  # PERBANDINGAN STRATEGI: STRATEGI LAMA beside STRATEGI BARU


def compare(symbol: str, tf: str = strategy.INSTITUTIONAL_TF, bars_wanted: int | None = None,
            inst_strategy: str | None = None) -> dict:
    """STRATEGI LAMA (SMC) beside STRATEGI BARU (institusional) on the same closed candles of one pair, each with its
    own learned setting: their trades (live journal rows in place of their re-simulated twins, as on the training
    chart), their statistics side by side, where they held positions at the same time and one journal
    of both. The statistics are the simulations on these candles; live rows are the journal actually recorded.
    Where the two held positions at the same time: _meetings. `inst_strategy`: one of the repository's strategies to
    draw instead of the active one (its own rules; live rows only for the active one). Every one of its strategies is
    also measured on the same candles ("strategies"), and its M1 scalper on the last days of M1 bars ("scalper")."""
    inst = instruments.resolve(symbol)
    if not strategy.covers(inst.symbol) or tf != strategy.INSTITUTIONAL_TF:
        raise LabInvalid(f"Perbandingan strategi tersedia untuk 28 pair forex, emas dan perak di timeframe 15M "
                         f"(strategi baru tidak berlaku untuk {inst.symbol} {tf.upper()}).")
    bars = history(inst, tf, max(200, min(MAX_TRAIN_BARS, bars_wanted)) if bars_wanted else None)
    if bars is None or len(bars) < 50:
        bars = market_data.load(inst, tf)
    bars = closed_bars(bars, tf)  # both strategies on exactly the same finished candles
    if len(bars) < 100:
        raise LabInvalid(f"Data {inst.symbol} {tf.upper()} belum cukup untuk dibandingkan ({len(bars)} candle).")
    tf_sec = TF_SECONDS.get(tf, 3600)
    t = bars.time
    t0, t1 = int(t[0]), int(t[-1])
    split_t = int(t0 + (t1 - t0) * SPLIT)
    align = htf_alignment(inst, tf, bars, download=True)
    atr = indicators.atr(bars.high, bars.low, bars.close, 14)
    word = {1: "bullish", -1: "bearish"}
    sides, sims, used = {}, {}, {}
    chosen = inst_strategy if inst_strategy in institutional.ALL_STRATEGIES else None
    for method in COMPARED:
        source, version, p = active(inst.symbol, tf, method)
        if method == "smc":
            p = replace(p, take="both")
        elif chosen and chosen != p.strategy:  # another of the repository's strategies, as it runs there
            source, version, p = "pilihan", 0, replace(institutional_params(), strategy=chosen)
        used[method] = p
        r = smc.analyze(bars.open, bars.high, bars.low, bars.close, p.swing, p.internal) if method == "smc" else None
        sigs = signals(bars, p, r, align, symbol=inst.symbol)
        live = (_live_rows("WHERE symbol=? AND tf=? AND created_t >= ? AND created_t <= ?", (inst.symbol, tf, t0, t1), method)
                if source != "pilihan" else [])
        sims[method] = sigs
        sides[method] = {"source": source, "version": version, "params": asdict(p), "live": live,
                         "evidence": evidence(inst.symbol, tf, method),
                         "stats": _side_stats(sigs, bars, inst.symbol, split_t, atr, tf_sec), "liveStats": _live_metrics(live),
                         "breaks": [{"kind": b.kind, "direction": word[b.direction], "level": b.level, "scope": b.scope,
                                     "fromT": int(t[b.pivot_index]), "toT": int(t[b.index])}
                                    for st in ((r.swing, r.internal) if r is not None else ()) for b in st.breaks]}
    summary, met_smc, met_inst = _meetings(sims["smc"], sims["institutional"], len(bars) - 1)
    met = {"smc": met_smc, "institutional": met_inst}
    journal = []
    for method in COMPARED:
        info = sides[method]
        live_of = {(row["created_t"], row["direction"]): row for row in info["live"]}
        trades = []
        for s in sims[method]:
            created_t = int(t[s.created])
            m = met[method].get((s.created, s.direction))
            meet = {"kind": m[0], "otherT": int(t[m[1].opened]), "otherDirection": m[1].direction} if m else None
            twin = live_of.get((created_t, s.direction))
            if twin is not None:  # the live row takes the place of its twin and keeps where the twin met the other side
                if meet:
                    twin["meet"] = meet
                continue
            trades.append({**_row(inst, tf, info["version"], s, bars, created_t, None, used[method], tf_sec), "live": False,
                           "sample": "oos" if created_t >= split_t else "is", **({"meet": meet} if meet else {})})
        trades += [{**row, "live": True, "sample": "live"} for row in info["live"]]
        trades.sort(key=lambda row: row["created_t"])
        info["trades"] = trades
        journal += [{**row, "strategy": method} for row in trades]
        del info["live"]
    journal.sort(key=lambda row: (row["created_t"], row["strategy"]), reverse=True)
    _, _, running = active(inst.symbol, tf, "institutional")
    strategies = []
    for name in institutional.ALL_STRATEGIES:  # every strategy of the repository on the same candles
        q = used["institutional"] if name == used["institutional"].strategy else (
            running if name == running.strategy else replace(institutional_params(), strategy=name))
        xs = sims["institutional"] if name == used["institutional"].strategy else signals(bars, q, None, align, symbol=inst.symbol)
        label, script = institutional.RESEARCH.get(name, (name.replace("_", " "), "backtester.py"))
        strategies.append({"name": name, "label": label, "script": script, "params": asdict(q),
                           "shown": name == used["institutional"].strategy, "active": name == running.strategy,
                           "all": metrics(xs), "outOfSample": metrics([x for x in xs if t[x.created] >= split_t])})
    return {
        "instrument": inst.to_json(), "symbol": inst.symbol, "tf": tf, "strategy": strategy.current(),
        "symbols": list(institutional.SYMBOLS), "split": split_t, "contract": contract(inst),
        "pip": institutional.pip_size(inst.symbol), "from": t0, "to": t1, "bars": len(bars),
        "candles": [{"t": int(t[i]), "o": float(bars.open[i]), "h": float(bars.high[i]), "l": float(bars.low[i]),
                     "c": float(bars.close[i])} for i in range(len(bars))],
        "smc": sides["smc"], "institutional": sides["institutional"], "meetings": summary, "journal": journal,
        "source": institutional.SOURCE, "strategies": strategies, "scalper": _scalp_stats(inst, bars),
    }


def _activity(rows: list[dict], limit: int = 20) -> list[dict]:
    """Latest virtual-trading events (signal seen, entry, exit) of the live journal, newest first."""
    events = []
    for r in rows:
        for t, what in ((r["closed_t"] if r["status"] in CLOSED else None, r["status"]),
                        (r["opened_t"], "open"), (r["first_seen"], "signal")):
            if t:
                events.append({"t": t, "event": what, "symbol": r["symbol"], "tf": r["tf"], "market": r["market"]})
                break  # the latest stage of each signal
    events.sort(key=lambda e: e["t"], reverse=True)
    return events[:limit]


AI_STATUS = {"aktif": "AKTIF", "dijeda": "DIJEDA", "belajar": "BELAJAR"}


def _ai_pair(symbol: str, tf: str) -> dict:
    ev = evidence(symbol, tf, "ai")
    source, version, p = active(symbol, tf, "ai")
    rep = ((_params["ai"].get((symbol, tf)) or (0, None, {}))[2] if source == "asset" else
           (_groups["ai"].get((_market_of(symbol), tf)) or (0, None, {}))[2] if source == "group" else
           _evals["ai"].get((symbol, tf))) or {}
    valid = rep.get("validation") or rep.get("valid") or {}
    status = "aktif" if ev["qualified"] else "dijeda" if ev["paused"] else "belajar"
    return {"symbol": symbol, "tf": tf, "market": _market_of(symbol), "status": status, "label": AI_STATUS[status],
            "version": version, "source": source, "setup": p.trigger, "setupLabel": ai_strategy.LABELS.get(p.trigger, p.trigger),
            "trig": p.trig, "tpAtr": p.tp_atr, "slAtr": p.sl_atr, "hold": p.hold,
            "test": {k: ev.get(k) for k in ("trades", "wins", "winRate", "winRateLow", "expectancyR")},
            "validation": {k: valid.get(k) for k in ("trades", "wins", "winRate", "expectancyR")}, "live": ev["liveGuard"]}


def ai_board(limit: int = 400) -> dict:
    """STRATEGI AI (AI TRAINING tab and JARVIS's ai_strategy): every pair it has evaluated with its gate status —
    AKTIF (passes the 80 % gate, traded), DIJEDA (passed, but its live trades fell below 80 %: re-tuned first) or
    BELAJAR (not proven yet: its signals are recorded, not traded) — and the live record of its traded signals."""
    with _db_lock:
        _db("ai")
        keys = set(_evals["ai"]) | set(_params["ai"])
    pairs = [_ai_pair(symbol, tf) for symbol, tf in keys if not symbol.startswith("@")]
    order = {"aktif": 0, "dijeda": 1, "belajar": 2}
    pairs.sort(key=lambda x: (order[x["status"]], -(x["test"]["winRate"] or 0), -(x["test"]["trades"] or 0)))
    counts = {k: sum(1 for x in pairs if x["status"] == k) for k in order}
    live = [r for rows in _ai_closed_rows().values() for _, r in rows]
    wins = sum(1 for r in live if r > 0)
    return {"strategy": strategy.current(), "active": strategy.current() == "ai", "counts": counts, "evaluated": len(pairs),
            "gate": {"winRate": ai_strategy.GATE_WIN_RATE, "low": ai_strategy.GATE_LOW, "trades": ai_strategy.GATE_MIN_TRADES,
                     "validTrades": ai_strategy.GATE_VALID_TRADES, "liveWindow": ai_strategy.LIVE_WINDOW,
                     "liveMin": ai_strategy.LIVE_MIN_TRADES, "split": AI_SPLIT},
            "live": {"trades": len(live), "wins": wins, "winRate": round(wins / len(live), 4) if live else None,
                     "expectancyR": round(float(np.mean(live)), 3) if live else None},
            "pairs": pairs[:limit], "setups": ai_strategy.LABELS, "tuning": _progress.get("tuning")}


AI_EVOLVE_MAX = 6  # pairs evolved in one request (JARVIS waits for the answer)


def ai_evolve(symbol: str | None = None, tf: str | None = None, max_pairs: int = AI_EVOLVE_MAX) -> dict:
    """Evolve STRATEGI AI now (JARVIS's upgrade_ai_strategy, the page's EVOLUSI SEKARANG): one pair, one asset's
    timeframes, or — without a symbol — the paused pairs first, then those closest to the gate. Each is tuned on its
    full history like the background training does (a new setting only when it is better on the validation part),
    and reported before → after."""
    max_pairs = max(1, min(AI_EVOLVE_MAX, int(max_pairs or AI_EVOLVE_MAX)))
    if symbol:
        inst = instruments.resolve(symbol)
        tfs = [tf] if tf else ([t for t in CORE_TFS if t != "5m"] if getattr(inst, "core", False) else list(UNIVERSE_TFS))
        for t in tfs:
            market_data.timeframe(t)
        targets = [(inst, t) for t in tfs][:max_pairs]
    else:
        board = ai_board()["pairs"]
        ranked = [x for x in board if x["status"] == "dijeda"] + [x for x in board if x["status"] == "belajar"]
        targets = []
        for x in ranked[:max_pairs]:
            inst = instruments.find(x["symbol"])
            if inst is not None:
                targets.append((inst, x["tf"]))
    results = []
    for inst, t in targets:
        bars = history(inst, t)
        if bars is None or len(bars) < MIN_BARS["ai"]:
            results.append({"symbol": inst.symbol, "tf": t, "result": "data belum cukup",
                            "bars": 0 if bars is None else len(bars)})
            continue
        before = _ai_pair(inst.symbol, t)
        with _db_lock:
            _since(inst.symbol, t, int(time.time()), "ai")
            _db("ai").commit()
        upgrade = tune_pair(inst, t, bars, htf_alignment(inst, t, bars), level=1, method="ai")
        after = _ai_pair(inst.symbol, t)
        results.append({"symbol": inst.symbol, "tf": t, "upgraded": upgrade is not None, "before": before, "after": after,
                        "result": ("setelan baru v{}".format(after["version"]) if upgrade else "setelan lama tetap terbaik")})
    _ai_live["at"] = 0.0
    return {"results": results, "counts": ai_board()["counts"]}


def precision_level(ev: dict) -> str | None:
    """Highest precision mode a pair's evidence reaches (None = shadow / not proven)."""
    if not ev.get("qualified"):
        return None
    return next((label for _, label, low in reversed(PRECISION_MODES) if (ev.get("winRateLow") or 0) >= low), None)


def current_setup(inst: instruments.Instrument, tf: str, direction: int) -> dict | None:
    """The pending or open virtual-trading setup of a pair in `direction`: the live journal's newest, else the newest
    signal of the active setting on the analysis bars; with the evidence and precision level behind it."""
    if tf not in TF_SECONDS or not direction:
        return None
    method = method_of(inst.symbol, tf)
    source, version, p = active(inst.symbol, tf, method)
    rows = _live_rows("WHERE symbol=? AND tf=? AND direction=? AND status IN ('pending', 'open') ORDER BY created_t DESC LIMIT 1",
                      (inst.symbol, tf, direction), method)
    if rows:
        r = rows[0]
        setup = {"entry": r["entry"], "stop": r["stop"], "target": r["target"], "tp1": r["tp1"], "status": r["status"],
                 "createdT": r["created_t"], "manage": r["manage"] or "none", "live": True}
    else:
        bars = market_data.cached(inst, tf)
        if bars is not None and method in ("institutional", "ai"):
            bars = closed_bars(bars, tf)
        if bars is None or len(bars) < MIN_BARS[method]:
            return None
        sig = next((s for s in reversed(signals(bars, p, None, htf_alignment(inst, tf, bars), symbol=inst.symbol))
                    if s.direction == direction and s.status in ("pending", "open")), None)
        if sig is None:
            return None
        setup = {"entry": sig.entry, "stop": sig.stop, "target": sig.target, "tp1": sig.tp1, "status": sig.status,
                 "createdT": int(bars.time[sig.created]), "manage": sig.manage, "live": False}
    risk = abs(setup["entry"] - setup["stop"])
    ev = evidence(inst.symbol, tf, method)
    return {**setup, "rr": round(abs(setup["target"] - setup["entry"]) / risk, 2) if risk else None,
            "source": f"virtual trading v{version}" + {"institutional": " · institusional", "ai": " · strategi AI"}.get(method, ""),
            "paramSource": source, "evidence": ev, "level": precision_level(ev), "method": method}


BE_TEXT = {"1r": "stop pindah ke entry + spread saat harga mencapai +1R (dan saat TP1)",
           "tp1": "stop pindah ke entry + spread hanya setelah TP1 tercapai", "none": "stop tidak pernah dipindah"}


def cancel_rules(p: Params, tf: str) -> list[str]:
    if p.method == "ai":
        hours = TF_SECONDS.get(tf, 3600) * p.hold / 3600
        return [
            f"order limit {p.pull:g} × ATR di bawah (sell: di atas) close candle sinyal, berlaku {p.expiry} candle",
            "batal bila harga mencapai target sebelum entry, atau close menembus stop sebelum entry",
            f"target {p.tp_atr:g} × ATR dan stop {p.sl_atr:g} × ATR dari harga yang dibayar (limit + spread/biaya)",
            f"ditutup di harga pasar setelah {p.hold} candle ({hours:.0f} jam)" if hours < 72 else
            f"ditutup di harga pasar setelah {p.hold} candle ({hours / 24:.0f} hari)",
            f"hanya diperdagangkan bila setelan ini lolos gerbang win rate {ai_strategy.GATE_WIN_RATE:.0%} di data uji; "
            "dijeda otomatis bila trade live-nya turun di bawah itu",
            "satu posisi sekaligus per aset & timeframe",
        ]
    if p.method == "institutional":  # filled at the signal bar's close: nothing waits; how the open trade is run
        return [
            "entry langsung di harga close candle sinyal (tanpa order tertunda, tidak ada yang bisa batal)",
            f"setengah posisi ditutup di TP1 = {p.min_rr:g}R, sisanya di TP2 = {p.min_rr * 1.75:g}R; {BE_TEXT.get(p.breakeven, '')}",
            f"ditutup di harga pasar setelah {institutional.BT_TIMEOUT} candle 15M (6 jam) tanpa SL / TP2",
            "maksimal satu trade per hari" + (", hanya di jendela London 07:00–10:30 UTC dan New York 12:30–15:00 UTC"
                                              if p.killzone else ""),
        ]
    span = TF_SECONDS.get(tf, 3600) * p.expiry
    hours = span / 3600
    return [
        "struktur berbalik (CHoCH/BOS berlawanan di skala yang sama) sebelum harga menyentuh entry",
        "TP1 ikut puncak baru leg BOS/CHoCH selama belum entry (setup tidak dibatalkan)" if p.target == "tp12" else
        "harga mencapai target sebelum entry (peluang terlewat)",
        "harga close menembus stop loss sebelum entry (zona tidak valid)",
        "harga menyentuh area saat posisi lain di aset & timeframe ini masih berjalan (satu posisi sekaligus)",
        f"kedaluwarsa setelah {p.expiry} bar ({hours:.0f} jam) tanpa entry" if hours < 72 else
        f"kedaluwarsa setelah {p.expiry} bar ({hours / 24:.0f} hari) tanpa entry",
    ]


def reliability(symbol: str, tfs: list[str]) -> dict | None:
    """Measured accuracy of the SMC signals of this asset (proven evidence + qualified live trades) for the AI confluence."""
    trades = wins = 0
    for tf in tfs:
        method = method_of(symbol, tf)
        ev = evidence(symbol, tf, method)
        live = _live_metrics(_live_rows("WHERE symbol=? AND qualified=1 AND tf=?", (symbol, tf), method))
        trades += ev["trades"] + live["trades"]
        wins += ev["wins"] + live["wins"]
    if trades < 5:
        return None
    rate = wins / trades
    return {"trades": trades, "winRate": round(rate, 4), "factor": round(min(1.3, max(0.5, wilson_low(wins, trades) / 0.5)), 2)}


# ------------------------------------------------------------------ background loop

_progress = {"tracked": 0, "lastPass": None, "tuning": None, "tunedThisRun": 0, "lastTuned": None}
_seen_bars: dict[tuple[str, str], int] = {}
_failed: dict[tuple[str, str, str], float] = {}  # (method, symbol or @market, tf) -> time of the last failed tuning


def _pairs() -> list[tuple[instruments.Instrument, str]]:
    pairs = [(i, tf) for i in instruments.watchlist() for tf in CORE_TFS]
    core = {i.symbol for i in instruments.watchlist()}
    pairs += [(i, tf) for i in instruments.universe() if i.symbol not in core for tf in UNIVERSE_TFS]
    return pairs


def _pass() -> None:
    n = 0
    for inst, tf in _pairs():
        bars = market_data.cached(inst, tf)
        if bars is None or len(bars) < 120 or _seen_bars.get((inst.symbol, tf)) == id(bars):
            continue
        _seen_bars[(inst.symbol, tf)] = id(bars)
        try:
            track(inst, tf, bars)
            n += 1
        except Exception:
            log.exception("training track %s %s failed", inst.symbol, tf)
    _progress["tracked"] += n
    _progress["lastPass"] = int(time.time())


def _group_candidates(market: str, tf: str, pairs, method: str = "smc") -> list[tuple[instruments.Instrument, Bars]]:
    """Assets of one market & timeframe using `method`, with enough analysis bars, a stable spread of at most
    GROUP_MAX_PAIRS."""
    chosen = []
    for inst, t in pairs:
        if t == tf and inst.market == market and method_of(inst.symbol, t) == method:
            bars = market_data.cached(inst, tf)
            if bars is not None and len(bars) >= 200:
                chosen.append((inst, bars))
    chosen.sort(key=lambda x: hashlib.sha1(x[0].symbol.encode()).hexdigest())
    return chosen[:GROUP_MAX_PAIRS]


def _group_pairs(chosen: list[tuple[instruments.Instrument, Bars]], tf: str) -> list[tuple[str, Bars]]:
    """Long history of the chosen assets (downloaded in batches), each with the fresh tail of its analysis bars."""
    got = market_data.history_many([inst for inst, _ in chosen], tf)
    n = DEFAULT_TRAIN_BARS.get(tf, 6000)
    return [(inst.symbol, _last(_with_tail(got[inst.symbol], short) if isinstance(got.get(inst.symbol), Bars) else short, n))
            for inst, short in chosen]


def _due(key: tuple[str, str], last: dict, report: dict | None, now: float, method: str = "smc") -> bool:
    if now - _failed.get((method, *key), 0) < RETRY_AFTER:
        return False
    if (method == "ai" and not key[0].startswith("@") and now - last.get(key, 0) >= RETRY_AFTER
            and ai_guard(key[0], key[1])["paused"]):
        return True  # its live trades fell below the gate: evolve it now
    return (report or {}).get("basis") != basis_of(method) or now - last.get(key, 0) >= TUNE_EVERY


def _tune_next() -> None:
    if _lab.get("state") == "running":
        return  # the training lab has the CPU
    from . import session  # imported here: session imports this module

    if session.running():
        return  # so has a live training session
    last: dict[str, dict] = {m: {} for m in METHODS}
    for m, (sym, tf, lt) in _all_db("SELECT symbol, tf, last_tuned FROM tracking"):
        last[m][(sym, tf)] = lt
    now = time.time()
    pairs = _pairs()
    # group learning first: most assets inherit it (per strategy: the new one's group holds only its own pairs; an SMC
    # group part of whose pairs trade the new strategy keeps the setting it learned from all of them meanwhile)
    split = {(i.market, t) for i, t in pairs if method_of(i.symbol, t) != "smc"}
    for market, tf, m in sorted({(i.market, t, method_of(i.symbol, t)) for i, t in pairs}):
        if m == "smc" and (market, tf) in split:
            continue
        group = _groups[m].get((market, tf))
        if not _due((_group_key(market), tf), last[m], group[2] if group else None, now, m):
            continue
        chosen = _group_candidates(market, tf, pairs, m)
        if len(chosen) < GROUP_MIN_PAIRS:
            continue  # not enough assets with data yet: never blocks the per-asset tuning below
        _progress["tuning"] = f"grup {market} {tf}{' institusional' if m == 'institutional' else ''} ({len(chosen)} aset)"
        try:
            train_group(market, tf, _group_pairs(chosen, tf), m)
        except Exception:
            _failed[(m, _group_key(market), tf)] = time.time()
            log.exception("training group %s %s %s failed", m, market, tf)
        finally:
            _progress["tuning"] = None
        return
    # core first, then the universe; pairs evaluated on older data (or never) are due at once
    due = [(i, t) for i, t in pairs
           if (i.symbol, t) in last[method_of(i.symbol, t)]
           and _due((i.symbol, t), last[method_of(i.symbol, t)], _evals[method_of(i.symbol, t)].get((i.symbol, t)), now,
                    method_of(i.symbol, t))]
    for k, (inst, tf) in enumerate(due):
        short = market_data.cached(inst, tf)
        if short is None or len(short) < 200:
            continue
        if not market_data.history_cached(inst, tf):
            ahead = [i for i, t in due[k:k + 4 * PREFETCH] if t == tf][:PREFETCH]
            _progress["tuning"] = f"unduh riwayat panjang {tf} ({len(ahead)} aset)"
            market_data.history_many(ahead, tf)
        bars = history(inst, tf)
        if bars is None or len(bars) < 200:
            continue
        _progress["tuning"] = f"{inst.symbol} {tf}"
        try:
            tune_pair(inst, tf, bars, htf_alignment(inst, tf, bars))
            _progress["tunedThisRun"] += 1
            _progress["lastTuned"] = {"symbol": inst.symbol, "tf": tf, "market": inst.market, "at": int(time.time())}
        except Exception:
            _failed[(method_of(inst.symbol, tf), inst.symbol, tf)] = time.time()
            log.exception("training tune %s %s failed", inst.symbol, tf)
        finally:
            _progress["tuning"] = None
        return


# ------------------------------------------------------------------ training lab


MARKETS = ("forex", "saham-as", "saham-idx", "kripto")
LAB_MAX_ASSETS = 150  # assets per market & timeframe (core watchlist first, then a stable spread of the universe)


class LabBusy(EngineError):
    status = 409
    code = "lab_busy"


class LabInvalid(EngineError):
    status = 400
    code = "invalid_argument"


_lab_lock = threading.Lock()
_lab: dict = {"state": "idle"}
_lab_stop = threading.Event()


def lab_plan(markets: list[str], tfs: list[str]) -> list[tuple[str, str, list[instruments.Instrument]]]:
    core = list(instruments.watchlist())
    names = {i.symbol for i in core}
    universe = sorted((i for i in instruments.universe() if i.symbol not in names),
                      key=lambda i: hashlib.sha1(i.symbol.encode()).hexdigest())
    plan = []
    for market in markets:
        for tf in tfs:
            insts = [i for i in core if i.market == market]
            if tf in UNIVERSE_TFS + ("1w",):
                insts += [i for i in universe if i.market == market][:max(0, LAB_MAX_ASSETS - len(insts))]
            if insts:
                plan.append((market, tf, insts[:LAB_MAX_ASSETS]))
    return plan


def lab_status() -> dict:
    with _lab_lock:
        out = json.loads(json.dumps(_lab, default=str))
    total = out.get("total") or 0
    out["progressPct"] = round(100 * (out.get("done") or 0) / total, 1) if total else None
    out["markets_all"], out["tfs_all"], out["maxBars"] = list(MARKETS), list(CORE_TFS), MAX_TRAIN_BARS
    out["defaultBars"] = DEFAULT_TRAIN_BARS
    return out


def _lab_set(**kw) -> None:
    with _lab_lock:
        _lab.update(kw)


def lab_start(markets: list[str], tfs: list[str], bars: int) -> dict:
    """Train the chosen markets × timeframes on the last `bars` candles, at full CPU speed, in the background."""
    markets = [m for m in MARKETS if m in set(markets or [])]
    tfs = [t for t in CORE_TFS if t in set(tfs or [])]
    if not markets or not tfs:
        raise LabInvalid("Pilih minimal satu pasar dan satu timeframe.")
    try:
        bars = int(bars)
    except (TypeError, ValueError):
        raise LabInvalid("Jumlah candle harus angka.") from None
    if not 200 <= bars <= MAX_TRAIN_BARS:
        raise LabInvalid(f"Jumlah candle 200 – {MAX_TRAIN_BARS}.")
    with _lab_lock:
        if _lab.get("state") == "running":
            raise LabBusy("Training lab masih berjalan; hentikan dulu.")
        from . import session

        if session.running():
            raise LabBusy("Training live masih berjalan; hentikan dulu.")
        plan = lab_plan(markets, tfs)
        _lab.clear()
        _lab.update({"state": "running", "markets": markets, "tfs": tfs, "bars": bars, "total": sum(len(p[2]) for p in plan),
                     "done": 0, "skipped": 0, "current": None, "trades": 0, "wins": 0, "totalR": 0.0, "upgrades": 0,
                     "groups": [], "startedAt": int(time.time()), "finishedAt": None, "error": None})
        _lab_stop.clear()
    threading.Thread(target=_lab_run, args=(plan, bars), daemon=True, name="training-lab").start()
    return lab_status()


def lab_stop() -> dict:
    _lab_stop.set()
    return lab_status()


def _lab_run(plan, bars: int) -> None:
    state = "done"
    try:
        for market, tf, insts in plan:
            if _lab_stop.is_set():
                break
            _lab_set(current={"market": market, "tf": tf, "symbol": None, "stage": f"unduh riwayat {len(insts)} aset"})
            got = market_data.history_many(insts, tf)
            pairs = []
            for inst in insts:
                long, short = got.get(inst.symbol), market_data.cached(inst, tf)
                full = _last(_with_tail(long, short) if isinstance(long, Bars) else short, bars)
                if full is not None and len(full) >= 200:
                    pairs.append((inst, full))
            with _lab_lock:
                _lab["skipped"] += len(insts) - len(pairs)
                _lab["done"] += len(insts) - len(pairs)
                row = {"market": market, "tf": tf, "assets": len(pairs), "bars": int(np.median([len(b) for _, b in pairs])) if pairs else 0,
                       "trades": 0, "wins": 0, "totalR": 0.0, "upgrades": 0, "aligned": None}
                _lab["groups"].append(row)
            # each strategy's group from the pairs that use it; an SMC group part of whose pairs trade the new
            # strategy keeps the setting it learned from all of them
            split = any(method_of(inst.symbol, tf) != "smc" for inst, _ in pairs)
            for m in METHODS:
                members = [(inst.symbol, b) for inst, b in pairs if method_of(inst.symbol, tf) == m]
                if m == "smc" and split:
                    continue
                if len(members) >= GROUP_MIN_PAIRS and not _lab_stop.is_set():
                    _lab_set(current={"market": market, "tf": tf, "symbol": None,
                                      "stage": f"grup {len(members)} aset{' institusional' if m == 'institutional' else ''}"})
                    train_group(market, tf, members, m)
            for inst, b in pairs:
                if _lab_stop.is_set():
                    break
                _lab_set(current={"market": market, "tf": tf, "symbol": inst.symbol, "stage": "tuning", "bars": len(b)})
                upgrade = tune_pair(inst, tf, b, htf_alignment(inst, tf, b, download=True))
                oos = (_evals[method_of(inst.symbol, tf)].get((inst.symbol, tf)) or {}).get("outOfSample") or {}
                with _lab_lock:
                    row["trades"] += oos.get("trades", 0) or 0
                    row["wins"] += oos.get("wins", 0) or 0
                    row["totalR"] = round(row["totalR"] + (oos.get("totalR") or 0), 2)
                    row["upgrades"] += 1 if upgrade else 0
                    _lab["trades"] += oos.get("trades", 0) or 0
                    _lab["wins"] += oos.get("wins", 0) or 0
                    _lab["totalR"] = round(_lab["totalR"] + (oos.get("totalR") or 0), 2)
                    _lab["upgrades"] += 1 if upgrade else 0
                    _lab["done"] += 1
            with _lab_lock:
                row["winRate"] = round(row["wins"] / row["trades"], 4) if row["trades"] else None
        if _lab_stop.is_set():
            state = "stopped"
    except Exception as exc:  # reported in the status; the engine keeps running
        log.exception("training lab failed")
        state = "error"
        _lab_set(error=str(getattr(exc, "message", exc))[:200])
    finally:
        _lab_set(state=state, current=None, finishedAt=int(time.time()))


def _loop() -> None:
    time.sleep(90)
    last_pass = 0.0
    while True:
        if time.time() - last_pass >= 60:
            try:
                _pass()
            except Exception:
                log.exception("training pass failed")
            last_pass = time.time()
        try:
            _tune_next()
        except Exception:
            log.exception("training tuner failed")
        time.sleep(5)


_started = False


def start() -> None:
    global _started
    if _started:
        return
    _started = True
    with _db_lock:
        for m in METHODS:
            _db(m)  # load the upgraded parameters before the first analyses
    threading.Thread(target=_loop, daemon=True, name="training").start()
