"""STRATEGI BARU (institutional.py, from karidasd/forex-institutional-scalper): bar aggregation, the backtester's trade
management and live-journal handling, the strategy setting and its separate records (synthetic bars, no network).

Equality with the repository's own code is checked by tools/institutional_diff.py on recorded market data."""

import json
from datetime import datetime, timezone
from types import SimpleNamespace

import numpy as np
import pytest

from app import institutional as inst_mod
from app import session, strategy, training
from app.market_data import Bars

MONDAY = int(datetime(2025, 1, 6, tzinfo=timezone.utc).timestamp())  # a Monday, 00:00 UTC
PIP = 0.0001


def make(t, o, h, l, c, v=None):
    t = np.asarray(t, dtype=np.int64)
    v = np.zeros(len(t)) if v is None else np.asarray(v, dtype=float)
    return Bars(t, *(np.asarray(x, dtype=float) for x in (o, h, l, c)), v, 0.0)


@pytest.fixture
def store(tmp_path, monkeypatch):
    """Fresh records of both strategies in a temporary data folder; every asset belongs to the forex market."""
    monkeypatch.setenv("SHARX_DATA_DIR", str(tmp_path))
    monkeypatch.setattr(training, "_market_of", lambda symbol: "forex")
    training.reset_state()
    yield tmp_path
    training.reset_state()


# ------------------------------------------------------------------ bars from the same feed


def test_daily_bars_join_sundays_opening_hour_to_monday_and_weeks_start_on_monday():
    fri = MONDAY - 3 * 86400
    t = [fri + 20 * 3600, MONDAY - 3600, MONDAY, MONDAY + 23 * 3600 + 2700, MONDAY + 86400]
    b = make(t, [1, 2, 3, 4, 5], [10, 20, 30, 40, 50], [0.5, 1.5, 2.5, 3.5, 4.5], [1.1, 2.1, 3.1, 4.1, 5.1], [1, 2, 3, 4, 5])
    d = inst_mod.daily(b)
    assert list(d.time) == [fri, MONDAY, MONDAY + 86400]
    # Monday = Sunday 23:00 … Monday 23:45: open of Sunday's bar, extremes of both days, Monday's last close
    assert (d.open[1], d.high[1], d.low[1], d.close[1], d.volume[1]) == (2, 40, 1.5, 4.1, 9)
    w = inst_mod.weekly(d)
    assert list(w.time) == [MONDAY - 7 * 86400, MONDAY]
    assert (w.open[1], w.high[1], w.low[1], w.close[1]) == (2, 50, 1.5, 5.1)
    m15 = make(MONDAY + 900 * np.arange(8), np.arange(8), np.arange(8) + 1, np.arange(8) - 1, np.arange(8) + 0.5)
    h1 = inst_mod.hourly(m15)
    assert list(h1.time) == [MONDAY, MONDAY + 3600]
    assert list(h1.open) == [0, 4] and list(h1.high) == [4, 8] and list(h1.low) == [-1, 3] and list(h1.close) == [3.5, 7.5]


# ------------------------------------------------------------------ trade management (one bar at a time)


def trade(**kw):
    """BUY at 1.1000, stop 20 pips below; 1R = 1.1020, TP1 = 2R = 1.1040, TP2 = 3.5R = 1.1070."""
    base = dict(direction=1, strategy="MTF_TREND", index=0, entry=1.1000, stop=1.0980, tp1=1.1040, tp2=1.1070,
                one_r=1.1020, sl_pips=20.0, reason="")
    return inst_mod.Trade(**{**base, **kw})


def run(a, rows, breakeven="1r", exact=False, last_close=1.1000, length=None):
    """Bars after the signal bar 0: rows of (high, low); the trade is managed until it closes."""
    n = (length or len(rows)) + 1
    h, l, c = np.full(n, 1.1001), np.full(n, 1.0999), np.full(n, 1.1000)
    for i, (hi, lo) in enumerate(rows, start=1):
        h[i], l[i] = hi, lo
    c[-1] = last_close
    for i in range(1, n):
        if inst_mod.manage(a, i, h, l, c, PIP, 2.0, breakeven, exact):
            break
    return a


def test_break_even_at_plus_one_r_then_stopped_is_zero():
    a = run(trade(), [(1.1021, 1.1002), (1.1005, 1.1000)])
    assert (a.status, a.r, a.closed, a.be_index) == ("BE", 0.0, 2, 1)
    assert a.exit == pytest.approx(1.1000 + 1.2 * PIP)  # the stop moved to entry + spread
    # as in the repository, the moved stop counts on the same bar: +1R, then back below entry + spread
    same = run(trade(), [(1.1021, 1.1001)])
    assert (same.status, same.r, same.closed) == ("BE", 0.0, 1)


def test_break_even_only_after_tp1_keeps_the_stop_until_then():
    a = run(trade(), [(1.1021, 1.1001), (1.1005, 1.1000), (1.1041, 1.1010), (1.1015, 1.1001)], breakeven="tp1")
    assert (a.status, a.r, a.tp1_index, a.be_index, a.closed) == ("WIN_BE", 1.0, 3, None, 4)


def test_without_break_even_a_stop_after_tp1_loses_the_rest():
    rows = [(1.1041, 1.1010), (1.1015, 1.0990), (1.1000, 1.0979)]
    a = run(trade(), rows, breakeven="none")
    assert (a.status, a.r) == ("WIN_HALF", 0.5)  # +1R on the half at TP1, −1R on the other half (0.5 × 2 − 0.5)
    assert (run(trade(), rows, breakeven="none", exact=True).status, run(trade(), rows, breakeven="none", exact=True).r) == ("WIN_BE", 1.0)


def test_tp2_after_tp1_and_a_bar_touching_stop_and_target_is_the_stop():
    a = run(trade(), [(1.1041, 1.1010), (1.1071, 1.1030)])
    assert (a.status, a.r, a.exit) == ("WIN_FULL", 2.75, 1.1070)  # 0.5 × 2 + 0.5 × 3.5
    # one bar through +1R, TP1 and the stop: the order inside the bar is unknown, the stop counts (the repository
    # moves the stop to entry first and books 0 R)
    both = [(1.1045, 1.0975)]
    assert (run(trade(), both).status, run(trade(), both).r) == ("LOSS", -1.0)
    assert (run(trade(), both, exact=True).status, run(trade(), both, exact=True).r) == ("BE", 0.0)


def test_time_limit_after_tp1_keeps_the_half_taken():
    a = run(trade(), [(1.1041, 1.1010)], breakeven="none", last_close=1.1010, length=24)
    assert a.status == "TIMEOUT" and a.closed == 24
    assert a.pnl == pytest.approx(0.5 * 2.0 + 0.5 * 0.5)  # half at TP1 (2R) + the rest at +10 pips = +0.5R
    ex = run(trade(), [(1.1041, 1.1010)], breakeven="none", last_close=1.1010, length=24, exact=True)
    assert ex.pnl == pytest.approx(0.5)  # the repository counts the whole position at the closing price


# ------------------------------------------------------------------ the backtester on bars


def session_bars(extra=10, after=None):
    """Monday and Tuesday on M15 (flat, ±2 pips); Tuesday's Asian range 1.0990–1.1010 (20 pips); at 12:30 a bar
    sweeps the Asian low and the 12:45 bar closes back inside: a SESSION_TARGET buy at bar 147. `after`: (high, low)
    of the bars after it."""
    n = 148 + extra
    t = MONDAY + 900 * np.arange(n)
    c = np.full(n, 1.1000)
    h, l = c + 0.0002, c - 0.0002
    h[100], l[110] = 1.1010, 1.0990
    h[146], l[146], c[146] = 1.0996, 1.0984, 1.0992
    h[147], l[147], c[147] = 1.0997, 1.0991, 1.0995
    c[148:] = 1.0995
    h[148:], l[148:] = 1.0997, 1.0993
    for k, (hi, lo) in enumerate(after or [], start=148):
        h[k], l[k] = hi, lo
    return make(t, c, h, l, c)


def test_session_target_trade_still_running_on_the_last_bar_is_returned_open():
    b = session_bars()
    live = inst_mod.backtest("EURUSD", b, inst_mod.hourly(b), inst_mod.daily(b), "SESSION_TARGET")
    assert [(x.index, x.direction, x.status) for x in live] == [(147, 1, "open")]
    x = live[0]
    assert x.entry == round(1.0995 + 1.2 * PIP, 5) and x.level == pytest.approx(1.0990)
    assert 8 <= x.sl_pips <= 50 and x.tp1 == round(x.entry + 2.0 * x.sl_pips * PIP, 5)
    # the repository ends 5 bars before its data and drops a trade still running
    assert inst_mod.backtest("EURUSD", b, None, None, "SESSION_TARGET", exact=True) == []


def test_a_stored_trade_resumed_on_later_bars_ends_as_in_the_backtest():
    b = session_bars(extra=12, after=[(1.1020, 1.0994)] * 3 + [(1.1030, 1.0990), (1.0998, 1.0980)])
    done = inst_mod.backtest("EURUSD", b, None, inst_mod.daily(b), "SESSION_TARGET")[0]
    assert done.status in ("BE", "LOSS", "WIN_BE", "WIN_FULL", "TIMEOUT")
    stored = inst_mod.Trade(done.direction, done.strategy, done.index, done.entry, done.stop, done.tp1, done.tp2,
                            done.one_r, done.sl_pips, "")
    again = inst_mod.resume("EURUSD", b, stored)
    assert (again.status, again.closed, again.exit, again.r) == (done.status, done.closed, done.exit, done.r)


def test_unknown_previous_day_pivots_block_mtf_trend_but_not_in_exact_mode():
    rng = np.random.default_rng(7)
    n = 96 * 3
    c = 1.1 + np.cumsum(rng.normal(0.00012, 0.0004, n))  # a steady rise over three days
    b = make(MONDAY + 900 * np.arange(n), c, c + 0.0004, c - 0.0004, c)
    exact = inst_mod.backtest("EURUSD", b, inst_mod.hourly(b), None, "MTF_TREND", require_killzone=False, exact=True)
    live = inst_mod.backtest("EURUSD", b, inst_mod.hourly(b), None, "MTF_TREND", require_killzone=False)
    assert exact and not live  # without D1 bars the repository trades without its pivot filter, SHARX does not


# ------------------------------------------------------------------ the strategy setting


def test_strategy_setting_is_stored_and_covers_only_its_instruments_on_15m(tmp_path, monkeypatch):
    monkeypatch.setenv("SHARX_DATA_DIR", str(tmp_path))
    strategy.forget()
    try:
        assert strategy.current() == "smc" and strategy.method_for("EURUSD", "15m") == "smc"
        out = strategy.set_current("institutional")
        assert out["strategy"] == "institutional" and len(out["institutional"]["symbols"]) == 30
        assert json.loads((tmp_path / "strategy.json").read_text()) == {"strategy": "institutional"}
        strategy.forget()  # read back from the file
        assert strategy.method_for("EURUSD", "15m") == "institutional"
        assert strategy.method_for("XAUUSD", "15m") == "institutional"
        assert strategy.method_for("EURUSD", "1h") == "smc" and strategy.method_for("AAPL", "15m") == "smc"
        with pytest.raises(strategy.InvalidStrategy):
            strategy.set_current("magic")
        (tmp_path / "strategy.json").write_text("{broken")
        strategy.forget()
        assert strategy.current() == "smc"  # unreadable: the old strategy
    finally:
        strategy.forget()


# ------------------------------------------------------------------ training: separate records, journal


def test_each_strategy_keeps_its_own_settings_and_database(store):
    strategy.set_current("institutional")
    assert training.active("EURUSD", "15m")[2] == training.institutional_params()
    assert training.active("EURUSD", "1h")[2] == training.default_params("1h")
    own = training.replace(training.institutional_params(), strategy="SESSION_TARGET", breakeven="tp1")
    training._params["institutional"][("EURUSD", "15m")] = (4, own, {})
    assert training.active("EURUSD", "15m") == ("asset", 4, own)
    assert training.active("EURUSD", "15m", "smc")[2] == training.default_params("15m")  # SMC record untouched
    strategy.set_current("smc")
    assert training.active("EURUSD", "15m")[2] == training.default_params("15m")
    assert (store / "training.db").exists() and (store / "training-institutional.db").exists()
    sizes = [training.grid_size("15m", level, "institutional") for level in range(3)]
    assert sizes == [6 + 7, 12 + 7, 24 + 7]  # the backtester's two strategies × settings, plus the 7 research strategies
    assert all(p.follows_rule for level in range(3) for p in training._grid("15m", level, "institutional"))


def test_saved_settings_are_loaded_into_their_own_strategy_only(store):
    db = training._db("institutional")
    own = training.replace(training.institutional_params(), breakeven="none")
    db.execute("INSERT INTO params VALUES ('GBPUSD', '15m', 2, ?, '{}', 0)", (json.dumps(training.asdict(own)),))
    db.execute("INSERT INTO params VALUES ('USDJPY', '15m', 1, ?, '{}', 0)",
               (json.dumps(training.asdict(training.default_params("15m"))),))  # an SMC setting does not belong here
    db.execute("INSERT INTO upgrades(symbol, tf, from_version, to_version, before, after, params, created) "
               "VALUES ('GBPUSD', '15m', 0, 2, '{}', '{}', '{}', 0)")
    db.commit()
    training.reset_state()
    training._db("institutional")
    assert set(training._params["institutional"]) == {("GBPUSD", "15m")}
    assert training._params["institutional"][("GBPUSD", "15m")][1].breakeven == "none"
    assert training._params["smc"] == {}


def test_backtester_trades_become_training_signals_with_break_even_counted_apart():
    p = training.institutional_params()
    be = run(trade(), [(1.1021, 1.1001), (1.1005, 1.1000)])
    win = run(trade(), [(1.1041, 1.1010), (1.1071, 1.1030)])
    loss = run(trade(), [(1.1005, 1.0975)])
    sigs = [training.inst_signal(x, p, "EURUSD") for x in (be, win, loss)]
    assert [(s.status, s.r) for s in sigs] == [("be", 0.0), ("win", 2.75), ("loss", -1.0)]
    assert sigs[0].be_hit == 1 and sigs[0].inst["bePrice"] == pytest.approx(1.1000 + 1.2 * PIP)
    assert all(s.fill == "close" and s.opened == s.created for s in sigs)
    m = training.metrics(sigs)
    assert (m["trades"], m["wins"], m["losses"], m["breakevens"]) == (3, 1, 1, 1)
    assert m["winRate"] == pytest.approx(1 / 3, abs=1e-4)  # a break-even trade is a trade, not a win
    with pytest.raises(training.LabInvalid):
        training.signals(session_bars(), p, symbol="AAPL")


def journal(store_inst, bars, monkeypatch):
    monkeypatch.setattr(training, "htf_alignment", lambda *a, **k: None)
    monkeypatch.setattr(training.newsctx, "score", lambda symbol: None)
    return training.track(store_inst, "15m", bars)


def session_setting():
    """The pair's own institutional setting: SESSION_TARGET (the synthetic bars trade it)."""
    p = training.replace(training.institutional_params(), strategy="SESSION_TARGET")
    training._params["institutional"][("EURUSD", "15m")] = (1, p, {})
    return p


def test_live_journal_records_the_running_trade_and_closes_it_later(store, monkeypatch):
    strategy.set_current("institutional")
    inst = SimpleNamespace(symbol="EURUSD", market="forex")
    session_setting()
    with training._db_lock:
        training._since("EURUSD", "15m", 0, "institutional")
    journal(inst, session_bars(), monkeypatch)
    rows = training._live_rows(method="institutional")
    assert [(r["status"], r["kind"], r["created_t"]) for r in rows] == [("open", "SESSION_TARGET", MONDAY + 147 * 900)]
    assert rows[0]["inst"]["oneR"] > rows[0]["entry"] and rows[0]["opened_t"] == rows[0]["created_t"]
    assert training._live_rows(method="smc") == []  # the SMC journal stays separate
    later = session_bars(extra=12, after=[(1.0997, 1.0975)])  # the next bar takes the stop
    journal(inst, later, monkeypatch)
    row = training._live_rows(method="institutional")[0]
    assert (row["status"], row["r"], row["closed_t"]) == ("loss", -1.0, MONDAY + 148 * 900)
    s = training.summary()
    assert s["liveAll"]["trades"] == 1 and s["strategy"]["strategy"] == "institutional"
    strategy.set_current("smc")
    assert training.summary()["liveAll"]["trades"] == 0  # hidden while the old strategy is chosen, not deleted
    assert len(training._live_rows(method="institutional")) == 1


def test_a_trade_already_over_when_first_seen_is_history_not_a_live_trade(store, monkeypatch):
    strategy.set_current("institutional")
    inst = SimpleNamespace(symbol="EURUSD", market="forex")
    session_setting()
    with training._db_lock:
        training._since("EURUSD", "15m", 0, "institutional")
    journal(inst, session_bars(extra=12, after=[(1.0997, 1.0975)]), monkeypatch)
    assert training._live_rows(method="institutional") == []


def test_a_running_trade_of_an_older_setting_is_advanced_with_its_own_rules(store, monkeypatch):
    strategy.set_current("institutional")
    inst = SimpleNamespace(symbol="EURUSD", market="forex")
    session_setting()
    with training._db_lock:
        training._since("EURUSD", "15m", 0, "institutional")
    journal(inst, session_bars(), monkeypatch)
    # the tuner now uses another setting that does not regenerate this trade
    training._params["institutional"][("EURUSD", "15m")] = (2, training.replace(training.institutional_params(),
                                                                               strategy="MTF_TREND"), {})
    one_r = training._live_rows(method="institutional")[0]["inst"]["oneR"]
    journal(inst, session_bars(extra=12, after=[(one_r + 0.0001, 1.0994), (1.0996, 1.0990)]), monkeypatch)
    row = training._live_rows(method="institutional")[0]
    assert (row["status"], row["r"], row["version"]) == ("be", 0.0, 1)  # +1R moved its stop to entry, then hit
    assert row["be_t"] == MONDAY + 148 * 900


def test_institutional_chart_and_session_only_for_its_instruments_on_15m(store):
    with pytest.raises(training.LabInvalid):
        training.chart("AAPL", "15m", method="institutional")
    with pytest.raises(training.LabInvalid):
        training.chart("EURUSD", "1h", method="institutional")
    with pytest.raises(training.LabInvalid):
        session.start("EURUSD", "1h", 1000, method="institutional")
    rules = training.cancel_rules(training.institutional_params(), "15m")
    assert any("24 candle" in r for r in rules) and any("+1R" in r for r in rules)


# ------------------------------------------------------------------ the plan (PLAN tab, JARVIS)


class SyntheticFeed(inst_mod.Feed):
    """Random-walk bars of every symbol and timeframe, the newest ending now."""

    STEP = {"M1": 60, "M5": 300, "M15": 900, "H1": 3600, "H4": 14400, "D1": 86400, "W1": 604800}

    def __init__(self, now):
        self._now = now

    def now(self):
        return self._now

    def events(self):
        return [{"currency": "USD", "impact": "High", "ts": self._now + 3600, "title": "CPI"}]

    def rates(self, symbol, tf, count):
        step = self.STEP[tf]
        rng = np.random.default_rng(abs(hash((symbol, tf))) % 2**32)
        base = 150.0 if "JPY" in symbol else 2000.0 if "XAU" in symbol else 25.0 if "XAG" in symbol else 1.1
        c = base * np.exp(np.cumsum(rng.normal(0, 0.0015 * (step / 900) ** 0.5, count)))
        t = (int(self._now) // step) * step - step * np.arange(count)[::-1]
        spread = np.abs(rng.normal(0, 0.001 * (step / 900) ** 0.5, count)) * c
        return make(t, c, c + spread, c - spread, c, rng.integers(10, 100, count))


def test_plan_is_json_ready_and_names_why_there_is_no_setup():
    now = MONDAY + 8 * 3600
    inst_mod._csm_cache.clear()
    out = inst_mod.plan("EURUSD", SyntheticFeed(now), spec={"size": 100000, "convert": "same", "account": "USD"})
    json.dumps(out)  # numpy values converted
    assert out["supported"] and out["symbol"] == "EURUSD" and set(out["profile"]["csm"]) == set(inst_mod.CURRENCIES)
    assert out["scalp"]["gates"] and isinstance(out["summary"], str)
    day = out["daytrade"]
    assert day["setup"] is not None or day["why"]
    if day["setup"]:
        assert day["setup"]["score"] >= inst_mod.MIN_QUALITY and out["sizing"]["lots"] >= 0.01
    assert inst_mod.plan("AAPL")["supported"] is False
    inst_mod._csm_cache.clear()


def test_an_smc_group_split_by_the_new_strategy_keeps_its_setting(store, monkeypatch):
    """While the new strategy trades part of forex 15m, the forex 15m SMC group is not retrained on the rest only."""
    strategy.set_current("institutional")
    covered = SimpleNamespace(symbol="EURUSD", market="forex", core=True)
    other = SimpleNamespace(symbol="USDIDR", market="forex", core=True)
    monkeypatch.setattr(training, "_pairs", lambda: [(covered, "15m"), (other, "15m"), (other, "1h")])
    monkeypatch.setattr(training, "_group_candidates", lambda market, tf, pairs, method="smc": [(covered, None)] * 10)
    monkeypatch.setattr(training, "_group_pairs", lambda chosen, tf: [])
    trained = []

    def fake_train(market, tf, pairs, method="smc"):  # records it as train_group does: done for now
        trained.append((market, tf, method))
        training._groups[method][(market, tf)] = (1, training.default_for(method, tf), {"basis": training.basis_of(method)})
        with training._db_lock:
            training._db(method).execute("INSERT OR REPLACE INTO tracking(symbol, tf, since, last_tuned) VALUES (?,?,?,?)",
                                         ("@" + market, tf, 0, int(__import__("time").time())))
    monkeypatch.setattr(training, "train_group", fake_train)
    for _ in range(4):
        training._tune_next()
    assert ("forex", "15m", "smc") not in trained
    assert ("forex", "15m", "institutional") in trained and ("forex", "1h", "smc") in trained


def test_a_running_trade_keeps_its_setting_when_the_new_one_trades_the_same_bar(store, monkeypatch):
    """The tuner moves to another break-even mode while a trade runs: the active setting generates the same trade
    (same bar and side); the stored one is neither replaced nor cancelled, and runs on with its own +1R rule."""
    strategy.set_current("institutional")
    inst = SimpleNamespace(symbol="EURUSD", market="forex")
    session_setting()
    with training._db_lock:
        training._since("EURUSD", "15m", 0, "institutional")
    journal(inst, session_bars(), monkeypatch)
    newer = training.replace(training.institutional_params(), strategy="SESSION_TARGET", breakeven="none")
    training._params["institutional"][("EURUSD", "15m")] = (2, newer, {})
    one_r = training._live_rows(method="institutional")[0]["inst"]["oneR"]
    journal(inst, session_bars(extra=12, after=[(one_r + 0.0001, 1.0994), (1.0996, 1.0990)]), monkeypatch)
    rows = training._live_rows(method="institutional")
    assert len(rows) == 1
    assert (rows[0]["status"], rows[0]["r"], rows[0]["version"], rows[0]["inst"]["breakeven"]) == ("be", 0.0, 1, "1r")
