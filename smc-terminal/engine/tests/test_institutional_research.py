"""Every strategy of karidasd/forex-institutional-scalper beyond its backtester: the research scripts' strategies and
its M1 scalper simulation (institutional.research / scalp_backtest), their trade management, and how the AI training
uses them (synthetic bars, no network). Equality with the scripts themselves: tools/institutional_diff.py."""

from datetime import datetime, timezone

import numpy as np
import pytest

from app import institutional as inst
from app import training
from app.market_data import Bars

PIP = 0.0001
MONDAY = int(datetime(2025, 1, 6, tzinfo=timezone.utc).timestamp())


@pytest.fixture
def store(tmp_path, monkeypatch):
    monkeypatch.setenv("SHARX_DATA_DIR", str(tmp_path))
    monkeypatch.setattr(training, "_market_of", lambda symbol: "forex")
    training.reset_state()
    yield tmp_path
    training.reset_state()


def path(*bars):
    """(high, low, close) arrays from (high, low, close) tuples; bar 0 is the signal bar."""
    h, l, c = (np.array([b[k] for b in bars], dtype=float) for k in range(3))
    return h, l, c


def buy(strategy="TREND_FVG", entry=1.1000, risk=10, tp1_r=2.0, tp2_r=3.5, be_r=1.0, **notes):
    stop = entry - risk * PIP
    return inst._new_trade(1, strategy, 0, entry, stop, tp1_r, tp2_r, be_r, PIP, "tes", **notes)


def run(a, h, l, c, step):
    for i in range(1, len(h)):
        if step(a, i, h, l, c):
            return a
    return a


def tp12(exact=False, **kw):
    return lambda a, i, h, l, c: inst.manage_tp12(a, i, h, l, c, PIP, 2.0, 3.5, 20, exact, **kw)


def test_every_strategy_of_the_repository_is_listed_once():
    assert inst.ALL_STRATEGIES == ("MTF_TREND", "SESSION_TARGET", "TREND_FVG", "MTF_MOMENTUM", "H1_FLOW", "SESSION_RANGE",
                                   "ULTIMATE", "OPTIMIZED", "SNIPER")
    assert set(inst._TP12) | {"SESSION_RANGE", "ULTIMATE"} == set(inst.RESEARCH)


def test_tp1_then_tp2_books_both_halves():
    h, l, c = path((1.1000, 1.0995, 1.1000), (1.1021, 1.1013, 1.1015), (1.1036, 1.1016, 1.1030))
    a = run(buy(), h, l, c, tp12())
    assert (a.status, a.r, a.tp1_index, a.closed) == ("WIN_FULL", 2.75, 1, 2)
    assert a.notes["stop"] == pytest.approx(1.1000 + 1.2 * PIP)  # the stop went to entry + spread at TP1


def test_a_bar_reaching_plus_one_r_and_the_stop_is_a_loss_unless_exact():
    h, l, c = path((1.1000, 1.0995, 1.1000), (1.1012, 1.0989, 1.1000))
    assert run(buy(), h, l, c, tp12()).status == "LOSS"  # SHARX: the order inside the bar is unknown
    assert run(buy(), h, l, c, tp12(exact=True)).status == "BE"  # the scripts move the stop first


def test_time_limit_after_tp1_keeps_the_half_taken():
    bars = [(1.1000, 1.0995, 1.1000), (1.1021, 1.1013, 1.1015)] + [(1.1016, 1.1014, 1.1015)] * 20
    h, l, c = path(*bars)
    a = run(buy(), h, l, c, tp12())
    assert a.status == "TIMEOUT" and a.r == pytest.approx(0.5 * 2.0 + 0.5 * 1.5)
    assert run(buy(), h, l, c, tp12(exact=True)).r == pytest.approx(1.5)  # the scripts: the whole position at market


def test_no_break_even_after_tp1_loses_the_other_half():
    h, l, c = path((1.1000, 1.0995, 1.1000), (1.1021, 1.1013, 1.1015), (1.1015, 1.0985, 1.0990))
    step = lambda exact: (lambda a, i, h, l, c: inst.manage_tp12(a, i, h, l, c, PIP, 1.8, 3.0, 20, exact, early_be=False, be_at_tp1=False))  # noqa: E731
    assert run(buy(tp1_r=1.8, tp2_r=3.0, be_r=0.9), h, l, c, step(False)).r == pytest.approx(0.4)
    assert run(buy(tp1_r=1.8, tp2_r=3.0, be_r=0.9), h, l, c, step(True)).r == pytest.approx(0.9)


def test_session_range_one_target_break_even_halfway_and_the_16_utc_close():
    t = MONDAY + 7 * 3600 + 900 * np.arange(6)
    a = inst.Trade(1, "SESSION_RANGE", 0, 1.1000, 1.0990, 1.1030, 1.1030, 1.1010, 10.0, "tes",
                   notes={"mid": 1.1015, "rr": 3.0})
    h, l, c = path((1.1000, 1.0995, 1.1000), (1.1016, 1.1013, 1.1014), (1.1031, 1.1008, 1.1030))
    run(a, h, l, c, lambda a, i, h, l, c: inst.manage_session_range(a, i, h, l, c, t, PIP))
    assert (a.status, a.r, a.be_index) == ("WIN", 3.0, 1)
    late = MONDAY + 16 * 3600 + 900 * np.arange(3)
    b = inst.Trade(-1, "SESSION_RANGE", 0, 1.1000, 1.1010, 1.0970, 1.0970, 1.0990, 10.0, "tes", notes={"mid": 1.0985, "rr": 3.0})
    h, l, c = path((1.1000, 1.0995, 1.1000), (1.1002, 1.0994, 1.0995))
    run(b, h, l, c, lambda a, i, h, l, c: inst.manage_session_range(a, i, h, l, c, late, PIP))
    assert (b.status, b.r) == ("SESSION_CLOSE", 0.5)


def test_ultimate_locks_then_trails_forward_only_from_the_next_bar():
    a = buy("ULTIMATE", tp1_r=1.8, tp2_r=3.5, lock=1.1008)
    h, l, c = path((1.1000, 1.0995, 1.1000), (1.1009, 1.1001, 1.1006), (1.1012, 1.1003, 1.1010), (1.1011, 1.1001, 1.1002))
    ema21 = np.array([1.0990, 1.0995, 1.1007, 1.1009])
    atr = np.full(4, 5 * PIP)
    run(a, h, l, c, lambda a, i, h, l, c: inst.manage_ultimate(a, i, h, l, c, PIP, ema21, atr))
    # bar 1 reaches +0.8R: the stop locks +0.2R; bar 2's EMA21 − 0.3 ATR (1.10055) raises it for bar 3, which hits it
    assert a.be_index == 1 and a.status == "PROFIT_TRAIL" and a.closed == 3 and a.exit == pytest.approx(1.10055)
    loosen = buy("ULTIMATE", tp1_r=1.8, tp2_r=3.5, lock=1.1008)
    h, l, c = path((1.1000, 1.0995, 1.1000), (1.1009, 1.1003, 1.1006), (1.1006, 1.1003, 1.1004))
    ema21 = np.array([1.0990, 1.1003, 1.1003])
    run(loosen, h, l, c, lambda a, i, h, l, c: inst.manage_ultimate(a, i, h, l, c, PIP, ema21, atr))
    assert loosen.stop_now == pytest.approx(1.1002)  # EMA21 − 0.3 ATR (1.10015) would loosen it: kept at +0.2R
    exact = buy("ULTIMATE", tp1_r=1.8, tp2_r=3.5, lock=1.1008)
    run(exact, h, l, c, lambda a, i, h, l, c: inst.manage_ultimate(a, i, h, l, c, PIP, ema21, atr, exact=True))
    assert exact.stop_now == pytest.approx(1.10015)  # the script moves it below the locked +0.2R


def trend(n=600, seed=3, drift=0.00004):
    rng = np.random.default_rng(seed)
    c = 1.10 + np.cumsum(drift + rng.normal(0, 0.0004, n))
    t = MONDAY + 900 * np.arange(n)
    spread = np.abs(rng.normal(0, 0.0003, n)) + 0.0002
    o = np.r_[c[0], c[:-1]]
    return Bars(t.astype(np.int64), o, np.maximum(o, c) + spread, np.minimum(o, c) - spread, c, np.zeros(n), 0.0)


@pytest.mark.parametrize("name", list(inst.RESEARCH))
def test_each_research_strategy_runs_on_m15_bars_in_both_modes(name):
    bars = trend()
    for exact in (False, True):
        trades = inst.research("EURUSD", bars, name, exact=exact)
        for a in trades:
            assert a.strategy == name and 0 <= a.index < len(bars) and a.sl_pips > 0
            assert a.status in ("open", "LOSS", "BE", "WIN_BE", "WIN_HALF", "WIN_FULL", "TIMEOUT", "WIN", "SESSION_CLOSE",
                                "PROFIT_TRAIL", "TP_MAX")
            if a.closed is not None:
                assert a.closed > a.index
        if exact:
            assert all(a.status != "open" for a in trades)  # the scripts drop a trade still running


def test_h1_flow_trades_sit_on_the_m15_bar_that_closes_their_hour():
    bars = trend(n=1600, seed=11, drift=0.00006)
    for a in inst.research("EURUSD", bars, "H1_FLOW"):
        assert int(bars.time[a.index]) % 3600 == 2700 and a.notes["h1"] >= 0


def test_scalper_runs_every_day_after_the_first_and_only_today_when_exact():
    rng = np.random.default_rng(9)
    n = 3 * 1440
    c = 1.10 + np.cumsum(rng.normal(0, 0.0003, n))
    t = MONDAY + 60 * np.arange(n)
    o = np.r_[c[0], c[:-1]]
    spread = np.abs(rng.normal(0, 0.0001, n)) + 0.00002
    m1 = Bars(t.astype(np.int64), o, np.maximum(o, c) + spread, np.minimum(o, c) - spread, c, np.zeros(n), 0.0)
    m5, m15 = inst._merge(m1, t // 300, (t // 300) * 300), inst._merge(m1, t // 900, (t // 900) * 900)
    for mode in inst.SCALP_BE_MODES:
        every = inst.scalp_backtest("EURUSD", m1, m5, m15, mode)
        today = inst.scalp_backtest("EURUSD", m1, m5, m15, mode, exact=True)
        assert len(every) > len(today) > 0
        assert all(int(m1.time[a.index]) // 86400 > int(t[0]) // 86400 for a in every)
        assert all(int(m1.time[a.index]) // 86400 == int(t[-1]) // 86400 for a in today)
        assert all(3.0 <= a.sl_pips <= 6.0 for a in every + today)
    with pytest.raises(ValueError):
        inst.scalp_backtest("EURUSD", m1, m5, m15, "SOMETIMES")


def test_scalper_statistics_say_when_the_m1_bars_have_no_range(store, monkeypatch):
    rng = np.random.default_rng(9)
    n = 3 * 1440
    c = 1.10 + np.cumsum(rng.normal(0, 0.0003, n))
    t = (MONDAY + 60 * np.arange(n)).astype(np.int64)
    o = np.r_[c[0], c[:-1]]
    spread = np.abs(rng.normal(0, 0.0001, n)) + 0.00002
    m1 = Bars(t, o, np.maximum(o, c) + spread, np.minimum(o, c) - spread, c, np.zeros(n), 0.0)
    flat = Bars(t, c, c, c, c, np.zeros(n), 0.0)  # one price a minute, as the free feed gives for some majors
    m5, m15 = inst._merge(m1, t // 300, (t // 300) * 300), inst._merge(m1, t // 900, (t // 900) * 900)
    feed = {"5m": m5}
    monkeypatch.setattr(training, "history", lambda i, tf, *a, **k: feed.get(tf))
    monkeypatch.setattr(training, "closed_bars", lambda b, tf: b)
    eur = training.instruments.resolve("EURUSD")
    feed["1m"] = m1
    good = training._scalp_stats(eur, m15)
    assert good["trades"] > 0 and good["flatShare"] == 0.0 and good["beMode"] == "TP1_THEN_BE"
    feed["1m"] = flat
    bad = training._scalp_stats(eur, m15)
    assert bad["trades"] == 0 and bad["flatShare"] == 1.0 and bad["winRate"] is None
    feed["1m"] = None
    assert training._scalp_stats(eur, m15) is None


def test_evaluations_made_before_every_strategy_was_searched_are_redone_first(store):
    now, key = 1_000_000.0, ("EURUSD", "15m")
    recent = {key: now - 60}
    assert training._due(key, recent, {"basis": training.HISTORY_BASIS}, now, "institutional") is True
    assert training._due(key, recent, {"basis": training.basis_of("institutional")}, now, "institutional") is False
    assert training._due(key, recent, {"basis": training.HISTORY_BASIS}, now, "smc") is False  # SMC is not re-done


def test_the_tuner_tries_every_strategy_and_the_journal_resumes_them(store):
    names = {p.strategy for p in training._institutional_grid(0)}
    assert names == set(inst.ALL_STRATEGIES)
    assert all(p.follows_rule for p in training._institutional_grid(2))
    bars = trend(n=900, seed=7, drift=0.00005)
    for name in inst.RESEARCH:
        p = training.replace(training.institutional_params(), strategy=name)
        for s in training.institutional_signals(bars, p, "EURUSD"):
            row = {"direction": s.direction, "kind": s.kind, "entry": s.entry, "stop": s.stop, "tp1": s.tp1,
                   "target": s.target, "inst": s.inst}
            if name in training.SINGLE_TARGET:
                assert s.tp1 is None
            again = inst.resume("EURUSD", bars, training.inst_trade(row, s.created))
            assert again.strategy == name
            if s.status != "open":  # the stored trade, advanced on its own, ends as the simulation did
                assert (again.r, again.closed) == (s.r, s.closed)
