"""Differential test of the new strategy: the code of karidasd/forex-institutional-scalper itself and SHARX's
app.institutional (exact=True) run on the same recorded bars, compared field by field. Test tool, not shipped.

usage (from engine/, with a clone of the repository and bars from tools/institutional_fixtures.py):
    .venv/bin/python -I tools/institutional_diff.py <repository clone> . <fixture folder> [part ...]
parts: components daytrade scalp backtest gates research scalpbt (default: all). research = the strategies of the
repository's research scripts (test_trend_fvg, test_mtf_momentum, test_h1_engine, test_session_target, test_ultimate,
test_loss_fixes, optimize_test); scalpbt = its M1 scalper simulation (test_3_be_modes) for each day of the M1 bars. Env: DIFF_SYMBOLS=EURUSD,GBPJPY (fewer symbols),
CUT_STEP=<seconds> (moments compared in the scalp part). The repository's news shield is kept off the network and
its MetaTrader data provider is replaced by the recorded bars. Prints the checks per part, the differences per
field and up to 12 examples.
"""
import math
import sys
from datetime import datetime, timezone

import numpy as np
import pandas as pd

REPO, ENGINE, FX = sys.argv[1:4]
PARTS = set(sys.argv[4:]) or {"components", "daytrade", "scalp", "backtest", "gates", "research", "scalpbt"}
import os
STEP = int(os.environ.get("CUT_STEP", "0") or 0)
sys.path.insert(0, ENGINE)
from app import institutional as inst  # noqa: E402
from app.market_data import Bars  # noqa: E402

sys.path.insert(1, REPO)
import news_shield  # noqa: E402

news_shield.NewsShield.load_calendar = lambda self, force_refresh=False: None  # no network, no cache file
import backtester  # noqa: E402
import confluence_scanner  # noqa: E402
import data_provider  # noqa: E402
import market_profiler  # noqa: E402
import order_flow_radar  # noqa: E402
import position_sizer  # noqa: E402
import recommendation_engine  # noqa: E402
import scalper_engine  # noqa: E402
import optimize_test  # noqa: E402
import test_3_be_modes  # noqa: E402
import test_h1_engine  # noqa: E402
import test_loss_fixes  # noqa: E402
import test_mtf_momentum  # noqa: E402
import test_session_target  # noqa: E402
import test_trend_fvg  # noqa: E402
import test_ultimate  # noqa: E402

FILES = {"M1": ["1m_hist", "1m"], "M5": ["5m_hist", "5m"], "M15": ["15m_hist"], "H1": ["1h_hist", "1h"], "H4": ["4h"], "D1": ["1d"], "W1": ["1w"]}
DEEP = [x for x in os.environ.get("DIFF_SYMBOLS", "EURUSD,GBPUSD,USDJPY,XAUUSD,GBPJPY,AUDUSD,EURJPY,XAGUSD,USDCAD,NZDUSD").split(",") if x]
_cache = {}


def fixture(symbol, tf):
    key = (symbol, tf)
    if key not in _cache:
        _cache[key] = None
        for name in FILES[tf]:
            try:
                d = np.load(f"{FX}/{symbol}_{name}.npz")
            except FileNotFoundError:
                continue
            _cache[key] = Bars(d["time"].astype(np.int64), d["open"].astype(float), d["high"].astype(float),
                               d["low"].astype(float), d["close"].astype(float), d["volume"].astype(float), 0.0)
            break
    return _cache[key]


class FixtureFeed(inst.Feed):
    """Bars opened at or before `cut` (the newest still forming), optionally with synthetic volume."""

    def __init__(self, cut, events=None, volume_seed=None):
        self.cut, self._events, self.volume_seed = cut, events, volume_seed

    def rates(self, symbol, tf, count):
        b = fixture(symbol, tf)
        if b is None:
            return None
        k = int(np.searchsorted(b.time, self.cut, side="right"))
        if k == 0:
            return None
        lo = max(0, k - count)
        vol = b.volume[lo:k]
        if self.volume_seed is not None:  # deterministic per bar time so both sides see the same volume
            rng = (b.time[lo:k] * 2654435761 + self.volume_seed) % 1000003
            vol = 50.0 + (rng % 400).astype(float) + np.where(rng % 7 == 0, 900.0, 0.0)
        return Bars(b.time[lo:k], b.open[lo:k], b.high[lo:k], b.low[lo:k], b.close[lo:k], vol, 0.0)

    def now(self):
        return float(self.cut)

    def events(self):
        return self._events


def frame(b):
    if b is None:
        return None
    return pd.DataFrame({"time": pd.to_datetime(b.time, unit="s"), "open": b.open, "high": b.high, "low": b.low,
                         "close": b.close, "volume": b.volume})


class FakeDP(data_provider.DataProvider):
    """The repository's DataProvider without MetaTrader: bars and quote from the fixture feed (get_atr inherited)."""

    def __init__(self, feed):
        self.feed, self.connected, self.cache_dir = feed, False, "unused"
        self._rates_cache, self._info_cache, self._selected_symbols = {}, {}, set()

    def get_rates(self, symbol, timeframe_str="M15", count=300):
        return frame(self.feed.rates(symbol, timeframe_str.upper(), count))

    def get_symbol_info(self, symbol):
        q = inst.quote(symbol, self.feed)
        if q is None:
            return None
        return {"symbol": symbol, "bid": q["bid"], "ask": q["ask"], "spread_pips": q["spread_pips"], "pip_size": q["pip_size"],
                "digits": q["digits"], "point": q["pip_size"] / 10.0, "tick_value": 1.0, "tick_size": q["pip_size"],
                "volume_min": 0.01, "volume_step": 0.01, "visible": True, "contract_size": 100000}

    def get_all_available_symbols(self, symbols=None):
        return list(symbols)


CUT = [0.0]


class Frozen(datetime):
    @classmethod
    def now(cls, tz=None):
        return datetime.fromtimestamp(CUT[0], tz or timezone.utc)


market_profiler.datetime = Frozen
news_shield.datetime = Frozen
scalper_engine.datetime = Frozen


def same(a, b, tol=1e-9):
    if a is None or b is None:
        return a is None and b is None
    if isinstance(a, (float, int, np.floating, np.integer)) and isinstance(b, (float, int, np.floating, np.integer)):
        if isinstance(a, float) and math.isnan(a):
            return isinstance(b, float) and math.isnan(b)
        return abs(float(a) - float(b)) <= tol * max(1.0, abs(float(a)))
    return a == b


class Report:
    def __init__(self, name):
        self.name, self.checks, self.fails, self.examples = name, 0, 0, []

    def check(self, label, a, b, ctx):
        self.checks += 1
        if not same(a, b):
            self.fails += 1
            if len(self.examples) < 12:
                self.examples.append(f"{ctx} {label}: repo={a!r} sharx={b!r}")

    def done(self, extra=""):
        print(f"[{self.name}] {self.checks} checks, {self.fails} differences {extra}")
        for e in self.examples:
            print("   ", e)
        return self.fails


def cuts_between(t0, t1, step):
    return list(range(int(t0), int(t1), int(step)))


def run_components(cuts):
    rep = Report("components")
    for cut in cuts:
        CUT[0] = cut
        feed = FixtureFeed(cut)
        dp = FakeDP(feed)
        scanner, profiler = confluence_scanner.ConfluenceScanner(dp), market_profiler.MarketProfiler(dp)
        csm_r, csm_s = profiler.calculate_currency_strength(), inst.currency_strength(feed)
        for c in inst.CURRENCIES:
            rep.check(f"csm {c}", csm_r[c], csm_s[c], cut)
        rep.check("csm order", list(csm_r), list(csm_s), cut)
        ses_r, ses_s = profiler.get_current_session_info(), inst.session_info(cut)
        rep.check("killzone", ses_r["is_killzone"], ses_s["is_killzone"], cut)
        for sym in DEEP:
            ctx = f"{datetime.fromtimestamp(cut, timezone.utc):%m-%d %H:%M} {sym}"
            d1, m15, m5 = feed.rates(sym, "D1", 25), feed.rates(sym, "M15", 100), feed.rates(sym, "M5", 100)
            if m15 is None or m5 is None or len(m5) < 30:
                continue
            r = scanner.detect_liquidity_sweeps(sym, frame(m15), frame(d1))
            s = inst.liquidity_sweep(sym, m15, d1)
            rep.check("sweep type", r.get("sweep_type", r.get("type")), s["type"], ctx)
            if r.get("sweep_detected"):
                rep.check("sweep level", r["sweep_level"], s["level"], ctx)
                rep.check("sweep wick", r["sweep_wick_extremum"], s["wick"], ctx)
                rep.check("sweep pips", r["sweep_pips"], s["pips"], ctx)
            if "asian_high" in r:
                for k in ("asian_high", "asian_low", "asian_range_pips", "pdh", "pdl"):
                    rep.check(k, r[k], s[k], ctx)
            r = scanner.calculate_session_vwap(frame(m5))
            s = inst.session_vwap(m5)
            for kr, ks in (("vwap", "vwap"), ("z_score", "z"), ("bias", "bias"), ("upper_2s", "upper_2s"), ("lower_1s", "lower_1s")):
                rep.check(f"vwap {kr}", r.get(kr), s.get(ks), ctx)
            r = scanner.detect_market_structure_shift(frame(m5))
            s = inst.structure_shift(m5)
            rep.check("choch type", r["type"], s["type"], ctx)
            rep.check("choch level", r.get("breakout_level"), s["level"], ctx)
            rep.check("swing high", r.get("recent_swing_high"), s["swing_high"], ctx)
            rep.check("swing low", r.get("recent_swing_low"), s["swing_low"], ctx)
            r = scanner.detect_fair_value_gaps(frame(m5))
            s = inst.fair_value_gap(m5)
            rep.check("fvg type", r["type"], s["type"], ctx)
            if r.get("active_fvg"):
                rep.check("fvg top", r["top"], s["top"], ctx)
                rep.check("fvg bottom", r["bottom"], s["bottom"], ctx)
            r = scanner.calculate_rsi_divergence(frame(m15))
            s = inst.rsi_divergence(m15)
            rep.check("rsi", r["rsi"], s["rsi"], ctx)
            rep.check("rsi divergence", r["divergence"], s["divergence"], ctx)
            r = profiler.get_htf_trend_bias(sym)
            s = inst.htf_bias(sym, feed)
            for kr, ks in (("bias", "bias"), ("d1_trend", "d1"), ("h4_trend", "h4"), ("h1_trend", "h1"), ("is_triple_aligned", "triple")):
                rep.check(f"htf {kr}", r[kr], s[ks], ctx)
            r = profiler.calculate_adr_profile(sym, frame(d1))
            s = inst.adr_profile(sym, d1)
            for k in ("adr_pips", "today_range_pips", "pct_consumed", "remaining_pips", "status"):
                rep.check(f"adr {k}", r[k], s[k], ctx)
            r = profiler.get_pair_strength_divergence(sym, csm_r)
            s = inst.divergence(sym, csm_s)
            rep.check("divergence", r["net_divergence"], s["net"], ctx)
            rep.check("div bias", r["bias"], s["bias"], ctx)
    return rep.done()


def run_daytrade(cuts, fix_rsi_key=False):
    rep = Report("daytrade" + (" (RSI key fixed in the repo)" if fix_rsi_key else ""))
    original = confluence_scanner.ConfluenceScanner.calculate_rsi_divergence
    if fix_rsi_key:  # what the repository means: its engine reads the divergence under "type"
        def patched(self, df, period=14):
            out = original(self, df, period)
            out["type"] = out["divergence"]
            return out
        confluence_scanner.ConfluenceScanner.calculate_rsi_divergence = patched
    setups = 0
    try:
        for cut in cuts:
            CUT[0] = cut
            feed = FixtureFeed(cut)
            dp = FakeDP(feed)
            engine = recommendation_engine.RecommendationEngine(dp)
            csm = engine.profiler.calculate_currency_strength()
            session = engine.profiler.get_current_session_info()
            for sym in DEEP:
                ctx = f"{datetime.fromtimestamp(cut, timezone.utc):%m-%d %H:%M} {sym}"
                r = engine.analyze_symbol(sym, csm, session)
                s = inst.day_trade(sym, feed, now=cut, exact=not fix_rsi_key)["setup"]
                rep.check("has setup", r is not None, s is not None, ctx)
                if r is None or s is None:
                    continue
                setups += 1
                for kr, ks in (("direction", "direction"), ("quality_score", "score"), ("entry_price", "entry"), ("stop_loss", "stop"),
                               ("take_profit_1", "tp1"), ("take_profit_2", "tp2"), ("sl_pips", "sl_pips"), ("tp1_pips", "tp1_pips"),
                               ("tp2_pips", "tp2_pips")):
                    rep.check(kr, r[kr], s[ks], ctx)
                rep.check("grade", r["grade"].split()[1], s["grade"], ctx)
    finally:
        confluence_scanner.ConfluenceScanner.calculate_rsi_divergence = original
    return rep.done(f"({setups} setups compared in full)")


def run_scalp(cuts, volume_seed=None):
    rep = Report("scalp" + (" (synthetic volume)" if volume_seed is not None else " (fixture volume)"))
    setups = 0
    for cut in cuts:
        CUT[0] = cut
        feed = FixtureFeed(cut, events=[], volume_seed=volume_seed)
        dp = FakeDP(feed)
        engine = scalper_engine.ScalperEngine(dp)
        engine.news_shield.events = []
        for sym in DEEP:
            ctx = f"{datetime.fromtimestamp(cut, timezone.utc):%m-%d %H:%M} {sym}"
            r = engine.analyze_scalp_symbol(sym)
            s = inst.scalp(sym, feed, now=cut, exact=True)["setup"]
            rep.check("has setup", r is not None, s is not None, ctx)
            if r is None or s is None:
                continue
            setups += 1
            for kr, ks in (("direction", "direction"), ("quality_score", "score"), ("entry_price", "entry"), ("stop_loss", "stop"),
                           ("take_profit_1", "tp1"), ("take_profit_2", "tp2"), ("sl_pips", "sl_pips"), ("tp1_pips", "tp1_pips"),
                           ("tp2_pips", "tp2_pips"), ("m5_adx", "m5_adx")):
                rep.check(kr, r[kr], s[ks], ctx)
            rep.check("be", r["execution_roadmap"]["be_price"], s["be"], ctx)
    return rep.done(f"({setups} setups compared in full)")


def run_gates(cuts):
    """The scalper's building blocks one by one, with synthetic volume so the volume parts are compared too."""
    rep = Report("scalper gates")
    for n, cut in enumerate(cuts):
        CUT[0] = cut
        feed = FixtureFeed(cut, volume_seed=29)
        dp = FakeDP(feed)
        engine = scalper_engine.ScalperEngine(dp)
        radar = order_flow_radar.OrderFlowRadar(dp)
        sizer = position_sizer.PositionSizer(dp)
        events = [{"title": "CPI", "country": "USD", "impact": "High", "timestamp": cut + 600, "time_utc": "", "forecast": "", "previous": ""},
                  {"title": "Rate", "country": "JPY", "impact": "High", "timestamp": cut - 1200, "time_utc": "", "forecast": "", "previous": ""},
                  {"title": "PMI", "country": "EUR", "impact": "Medium", "timestamp": cut + 60, "time_utc": "", "forecast": "", "previous": ""}]
        engine.news_shield.events = events
        mine_events = [{"title": e["title"], "currency": e["country"], "impact": e["impact"], "ts": e["timestamp"]} for e in events]
        for sym in DEEP:
            ctx = f"{datetime.fromtimestamp(cut, timezone.utc):%m-%d %H:%M} {sym}"
            m5 = feed.rates(sym, "M5", 80)
            m1 = feed.rates(sym, "M1", 100)
            if m5 is None or len(m5) < 30 or m1 is None or len(m1) < 30:
                continue
            adx_r = scalper_engine.compute_wilder_adx(frame(m5), 14).to_numpy()
            adx_s = inst.wilder_adx(m5.high, m5.low, m5.close, 14)
            rep.check("wilder adx", float(np.max(np.abs(adx_r - adx_s))), 0.0, ctx)
            rep.check("swing high", scalper_engine.find_swing_high(frame(m1)["high"].iloc[-15:], 8), inst._swing(m1.high[-15:], 8, True), ctx)
            rep.check("swing low", scalper_engine.find_swing_low(frame(m1)["low"].iloc[-15:], 8), inst._swing(m1.low[-15:], 8, False), ctx)
            rep.check("m1 atr", dp.get_atr(sym, "M1", period=10), inst.wilder_atr(m1, 10), ctx)
            r, s = radar.analyze_order_flow(sym), inst.order_flow(sym, feed)
            if r is None or s is None:
                rep.check("order flow none", r is None, s is None, ctx)
            else:
                for kr, ks in (("velocity_ratio", "velocity"), ("bar_range_pips", "range_pips"), ("displacement_ratio", "displacement"),
                               ("buyer_delta_pct", "buyer_pct"), ("delta_bias", "delta"), ("state_code", "state")):
                    rep.check(f"flow {kr}", r[kr], s[ks], ctx)
            r, s = engine.get_htf_liquidity_walls(sym, inst.pip_size(sym)), inst.htf_walls(sym, feed)
            rep.check("walls", [round(x, 9) for x in r["highs"]] + [round(x, 9) for x in r["lows"]],
                      [round(x, 9) for x in s["highs"]] + [round(x, 9) for x in s["lows"]], ctx)
            r, s = engine.news_shield.is_symbol_shielded(sym, 15), inst.news_shield(sym, mine_events, cut)
            rep.check("news blocked", r[0], s["blocked"], ctx)
            if n % 25 == 0:
                for sl in (3.0, 7.5, 14.9, 40.0):
                    for bal, risk in ((10000, 1.0), (2500, 0.5), (777, 2.0)):
                        r = sizer.calculate_lot_size(sym, sl, bal, risk)
                        s = inst.lot_size(sl, bal, risk, 1.0)  # the fake broker: tick size = pip, tick value 1
                        rep.check("lots", r["lot_size"], s["lots"], f"{ctx} sl={sl} bal={bal} risk={risk}")
                        rep.check("risk", r["risk_amount"], s["risk"], f"{ctx} sl={sl} bal={bal} risk={risk}")
    return rep.done()


def run_backtest():
    rep = Report("backtest")
    trades_total = 0
    for sym in DEEP:
        m15_all = fixture(sym, "M15")
        if m15_all is None:
            continue
        for bars_count in (1500, 3000, 5000):
            for end_offset in (0, 700):
                cut = int(m15_all.time[len(m15_all) - 1 - end_offset])
                feed = FixtureFeed(cut)
                dp = FakeDP(feed)
                bt = backtester.InstitutionalBacktester(dp)
                m15 = feed.rates(sym, "M15", bars_count)
                h1 = feed.rates(sym, "H1", max(60, int(bars_count / 3)))
                d1 = feed.rates(sym, "D1", 60)
                for strategy in inst.BT_STRATEGIES:
                    for killzone in (True, False):
                        for be in (True, False):
                            ctx = f"{sym} n={bars_count} end-{end_offset} {strategy} kz={killzone} be={be}"
                            r = bt.run_backtest(sym, strategy, bars_count=bars_count, require_killzone=killzone, use_breakeven=be)
                            s = inst.backtest(sym, m15, h1, d1, strategy, require_killzone=killzone, breakeven="1r" if be else "none", exact=True)
                            rt = r["trades_df"].to_dict("records") if r.get("total_trades") else []
                            rep.check("trades", len(rt), len(s), ctx)
                            for x, y in zip(rt, s):
                                trades_total += 1
                                c2 = f"{ctx} #{x['entry_index']}"
                                rep.check("entry_index", x["entry_index"], y.index, c2)
                                rep.check("direction", x["direction"], "BUY" if y.direction > 0 else "SELL", c2)
                                rep.check("stop_loss", x["stop_loss"], y.stop_now, c2)  # the repository keeps the moved stop
                                for kr, ks in (("entry_price", "entry"), ("take_profit_1", "tp1"),
                                               ("take_profit_2", "tp2"), ("sl_pips", "sl_pips"), ("pnl_r", "r"),
                                               ("exit_price", "exit"), ("status", "status")):
                                    rep.check(kr, x[kr], getattr(y, ks), c2)
                                rep.check("exit_time", int(pd.Timestamp(x["exit_time"]).timestamp()), int(m15.time[y.closed]), c2)
                            if r.get("total_trades"):
                                summ = inst.summary(s)
                                rep.check("win rate", r["win_rate"], summ["winRate"], ctx)
                                rep.check("profit factor", r["profit_factor"], summ["profitFactor"], ctx)
                                rep.check("max dd", r["max_drawdown_pct"], summ["maxDrawdownPct"], ctx)
                                rep.check("expectancy", r["expectancy_r"], summ["expectancyR"], ctx)
    return rep.done(f"({trades_total} trades compared)")


class _CapturePd:
    """pandas for test_loss_fixes, keeping the trade lists it turns into a DataFrame (the script only prints them)."""

    def __init__(self):
        self.captured = []

    def __getattr__(self, name):
        return getattr(pd, name)

    def DataFrame(self, *args, **kwargs):  # noqa: N802
        if args and isinstance(args[0], list) and args[0] and isinstance(args[0][0], dict) and "entry_index" in args[0][0]:
            self.captured.append(args[0])
        return pd.DataFrame(*args, **kwargs)


def run_research():
    """Each research script and app.institutional.research(..., exact=True) on the same bars: every trade field by
    field (signal bar, side, prices, final stop, break-even and TP1 flags, status, R) and the script's report."""
    rep = Report("research")
    capture = _CapturePd()
    test_loss_fixes.pd = capture
    trades_total = 0
    flags = {"TREND_FVG": True, "MTF_MOMENTUM": True, "H1_FLOW": True, "SNIPER": True, "OPTIMIZED": True}

    def compare(ctx, rt, st, fields):
        nonlocal trades_total
        rep.check("trades", len(rt), len(st), ctx)
        for x, y in zip(rt, st):
            trades_total += 1
            c2 = f"{ctx} #{x.get('idx', x.get('entry_index'))}"
            for kr, val in fields(y).items():
                rep.check(kr, x.get(kr), val, c2)

    def tp12_fields(y, name):
        out = {"idx": y.index, "dir": "BUY" if y.direction > 0 else "SELL", "entry": y.entry, "sl": y.stop_now,
               "tp1": y.tp1, "tp2": y.tp2, "one_r": y.one_r, "sl_pips": y.sl_pips, "status": y.status, "pnl_r": y.r,
               "tp1_hit": y.tp1_index is not None}
        if flags.get(name):
            out["be_activated"] = y.be_index is not None or (y.tp1_index is not None and name != "OPTIMIZED")
        return out

    def report(ctx, r, st):
        if not r:
            return
        summ = inst.summary(st)
        rep.check("total", r["total"], summ["trades"], ctx)
        rep.check("win rate", r["win_rate"], summ["winRate"], ctx)
        rep.check("profit factor", r["profit_factor"], summ["profitFactor"], ctx)
        rep.check("net %", r["net_gain_pct"], summ["netPct"], ctx)

    for sym in DEEP:
        m15_all = fixture(sym, "M15")
        if m15_all is None:
            continue
        for bars_count in (1500, 2500, 5000):
            for end_offset in (0, 700):
                cut = int(m15_all.time[len(m15_all) - 1 - end_offset])
                feed = FixtureFeed(cut)
                dp = FakeDP(feed)
                m15 = feed.rates(sym, "M15", bars_count)
                ctx0 = f"{sym} n={bars_count} end-{end_offset}"
                runs = (
                    ("TREND_FVG", lambda: test_trend_fvg.backtest_strategy_a_trend_fvg(dp, sym, bars_count),
                     lambda: inst.research(sym, m15, "TREND_FVG", exact=True)),
                    ("MTF_MOMENTUM", lambda: test_mtf_momentum.backtest_mtf_institutional(dp, sym, bars_count),
                     lambda: inst.research(sym, m15, "MTF_MOMENTUM", exact=True, h1=feed.rates(sym, "H1", int(bars_count / 3)),
                                           d1=feed.rates(sym, "D1", 60))),
                    ("SESSION_RANGE", lambda: test_session_target.test_session_range_target(dp, sym, bars_count),
                     lambda: inst.research(sym, m15, "SESSION_RANGE", exact=True)),
                    ("ULTIMATE", lambda: test_ultimate.test_ultimate_institutional(dp, sym, bars_count),
                     lambda: inst.research(sym, m15, "ULTIMATE", exact=True)),
                    ("SNIPER", lambda: optimize_test.run_sniper_backtest(dp, sym, bars_count),
                     lambda: inst.research(sym, m15, "SNIPER", exact=True)),
                )
                for name, repo_run, sharx_run in runs:
                    r, st = repo_run(), sharx_run()
                    rt = r["trades"].to_dict("records") if r else []
                    ctx = f"{ctx0} {name}"
                    if name == "SESSION_RANGE":
                        compare(ctx, rt, st, lambda y: {"idx": y.index, "dir": "BUY" if y.direction > 0 else "SELL", "entry": y.entry,
                                                        "sl": y.stop_now, "tp": y.tp2, "mid_target": y.notes["mid"], "sl_pips": y.sl_pips,
                                                        "rr_ratio": y.notes["rr"], "status": y.status, "pnl_r": y.r,
                                                        "be_activated": y.be_index is not None})
                    elif name == "ULTIMATE":
                        compare(ctx, rt, st, lambda y: {"idx": y.index, "dir": "BUY" if y.direction > 0 else "SELL", "entry": y.entry,
                                                        "sl": y.stop_now, "tp2": y.tp2, "target_lock": y.notes["lock"], "sl_pips": y.sl_pips,
                                                        "status": y.status, "pnl_r": y.r, "locked": y.be_index is not None})
                    else:
                        compare(ctx, rt, st, lambda y, nm=name: tp12_fields(y, nm))
                    report(ctx, r, st)
                # test_loss_fixes reads 2000 M15, 700 H1 bars whatever bars_count is: once per cut
                if bars_count == 2500:
                    capture.captured.clear()
                    test_loss_fixes.test_optimized_engine(dp, [sym])
                    rt = capture.captured[0] if capture.captured else []
                    st = inst.research(sym, feed.rates(sym, "M15", 2000), "OPTIMIZED", exact=True, h1=feed.rates(sym, "H1", 700))
                    compare(f"{ctx0} OPTIMIZED", rt, st, lambda y: {
                        "entry_index": y.index, "direction": "BUY" if y.direction > 0 else "SELL", "entry_price": y.entry,
                        "stop_loss": y.stop_now, "take_profit_1": y.tp1, "take_profit_2": y.tp2, "one_r": y.one_r, "sl_pips": y.sl_pips,
                        "status": y.status, "pnl_r": y.r, "tp1_hit": y.tp1_index is not None,
                        "be_activated": y.be_index is not None})
        h1_all = fixture(sym, "H1")
        if h1_all is not None:
            for count_h1 in (800, 1500):
                for end_offset in (0, 200):
                    cut = int(h1_all.time[len(h1_all) - 1 - end_offset])
                    feed = FixtureFeed(cut)
                    dp = FakeDP(feed)
                    r = test_h1_engine.test_h1_institutional(dp, sym, count_h1)
                    st = inst.h1_flow(sym, feed.rates(sym, "H1", count_h1), exact=True)
                    ctx = f"{sym} H1 n={count_h1} end-{end_offset} H1_FLOW"
                    compare(ctx, r["trades"].to_dict("records") if r else [], st, lambda y: tp12_fields(y, "H1_FLOW"))
                    report(ctx, r, st)
    return rep.done(f"({trades_total} trades compared)")


def run_scalp_bt():
    """test_3_be_modes.simulate_mode (one symbol, one mode) and app.institutional.scalp_backtest(..., exact=True) for the
    "today" of several cuts (each day of the M1 bars): trades, wins, losses, break-evens and the net R."""
    rep = Report("scalpbt")
    days = 0
    for sym in DEEP:
        m1_all = fixture(sym, "M1")
        if m1_all is None:
            continue
        test_3_be_modes.SCALP_SYMBOLS = [sym]
        day = m1_all.time // 86400
        for d in np.unique(day)[1:]:
            idx = np.nonzero(day == d)[0]
            for cut in {int(m1_all.time[idx[len(idx) // 2]]), int(m1_all.time[idx[-1]])}:
                feed = FixtureFeed(cut)
                dp = FakeDP(feed)
                days += 1
                for mode in inst.SCALP_BE_MODES:
                    r = test_3_be_modes.simulate_mode(dp, mode)
                    st = [x for x in inst.scalp_backtest(sym, feed.rates(sym, "M1", 2500), feed.rates(sym, "M5", 800),
                                                         feed.rates(sym, "M15", 400), mode, exact=True)]
                    ctx = f"{sym} cut={datetime.fromtimestamp(cut, timezone.utc):%m-%d %H:%M} {mode}"
                    rep.check("trades", r["trades"], len(st), ctx)
                    rep.check("wins", r["wins"], sum(1 for x in st if x.pnl > 0), ctx)
                    rep.check("losses", r["losses"], sum(1 for x in st if x.pnl < 0), ctx)
                    rep.check("bes", r["bes"], sum(1 for x in st if x.pnl == 0), ctx)
                    rep.check("net_r", r["net_r"], round(sum(x.pnl for x in st), 2), ctx)
    return rep.done(f"({days} days × 3 modes)")


if __name__ == "__main__":
    m5 = fixture("EURUSD", "M5")
    m1 = fixture("EURUSD", "M1")
    day_cuts = cuts_between(fixture("EURUSD", "M5").time[-900] + 100 * 300 + 60, m5.time[-1], 15 * 60 + 7)
    scalp_cuts = cuts_between(m1.time[0] + 100 * 60 + 30, m1.time[-1], (STEP or 5 * 60) + 3)
    fails = 0
    if "components" in PARTS:
        fails += run_components(day_cuts[::3])
    if "daytrade" in PARTS:
        fails += run_daytrade(day_cuts)
        fails += run_daytrade(day_cuts, fix_rsi_key=True)
    if "scalp" in PARTS:
        fails += run_scalp(scalp_cuts)
        fails += run_scalp(scalp_cuts, volume_seed=17)
    if "gates" in PARTS:
        fails += run_gates(scalp_cuts[::4])
    if "backtest" in PARTS:
        fails += run_backtest()
    if "research" in PARTS:
        fails += run_research()
    if "scalpbt" in PARTS:
        fails += run_scalp_bt()
    print("TOTAL DIFFERENCES:", fails)
