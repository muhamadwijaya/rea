"""AI TRAINING › PERBANDINGAN STRATEGI (training.compare): both strategies on the same closed candles, their statistics,
where they held positions at the same time, and one journal of both (synthetic bars and trades, no network)."""

from datetime import datetime, timezone

import numpy as np
import pytest

from app import training
from app.market_data import Bars

MONDAY = int(datetime(2025, 1, 6, tzinfo=timezone.utc).timestamp())
STEP = 900


@pytest.fixture
def store(tmp_path, monkeypatch):
    monkeypatch.setenv("SHARX_DATA_DIR", str(tmp_path))
    monkeypatch.setattr(training, "_market_of", lambda symbol: "forex")
    training.reset_state()
    yield tmp_path
    training.reset_state()


def bars(n=700):
    rng = np.random.default_rng(7)
    c = 1.10 * np.exp(np.cumsum(rng.normal(0, 0.0006, n)))
    t = MONDAY + STEP * np.arange(n)
    spread = np.abs(rng.normal(0, 0.0004, n)) * c
    return Bars(t.astype(np.int64), c, c + spread, c - spread, c, np.zeros(n), 0.0)


def sig(direction, created, opened, closed, status, r=None, entry=1.1000, risk=0.0010, kind="MTF_TREND", tp1=None):
    s = training.Signal(direction, kind, "institutional", created, entry, entry - direction * risk, entry + direction * 3 * risk,
                        status=status, opened=opened, closed=closed, r=r, tp1=entry + direction * 2 * risk if tp1 is None else tp1)
    return s


def test_meetings_pair_positions_open_at_the_same_time_by_direction():
    old = [sig(1, 10, 12, 30, "win", 1.0), sig(-1, 50, 51, 60, "loss", -1.0), sig(1, 100, None, 105, "cancelled")]
    new = [sig(1, 20, 20, 25, "win", 2.0), sig(1, 55, 55, 58, "loss", -1.0), sig(-1, 200, 200, None, "open")]
    summary, met_old, met_new = training._meetings(old, new, last=300)
    assert met_old[(10, 1)][0] == "same" and met_old[(10, 1)][1] is new[0]
    assert met_old[(50, -1)][0] == "opposite" and met_new[(55, 1)][0] == "opposite"
    assert (100, 1) not in met_old  # never filled: it held no position
    assert (200, -1) not in met_new  # still running from bar 200: nothing of the old strategy overlaps it
    assert summary["smc"] == {"same": 1, "opposite": 1, "alone": 0, "sameWinRate": 1.0, "sameClosed": 1}
    assert summary["institutional"] == {"same": 1, "opposite": 1, "alone": 1, "sameWinRate": 1.0, "sameClosed": 1}
    assert summary["opposedPairs"] == 1


def test_a_trade_meets_the_other_sides_trade_that_overlaps_it_longest():
    old = [sig(1, 10, 10, 40, "win", 1.0)]
    new = [sig(-1, 5, 5, 12, "loss", -1.0), sig(1, 15, 15, 39, "win", 1.0)]
    _, met_old, _ = training._meetings(old, new, last=100)
    assert met_old[(10, 1)] == ("same", new[1])


def test_side_stats_measure_what_the_trades_look_like_on_the_chart():
    b = bars(200)
    atr = np.full(len(b), 0.0005)
    # sells in the London (08:00 UTC) and New York (13:00) killzones, a buy in the Asian session (02:00 next day);
    # each a 10-pip stop, TP1 2R, TP2 3R
    london, new_york, asia = 8 * 4, 13 * 4, 26 * 4
    sigs = [sig(-1, london - 2, london, london + 8, "win", 2.5), sig(-1, new_york, new_york, new_york + 4, "loss", -1.0),
            sig(1, asia, asia, asia + 6, "win", 1.0), sig(1, 150, None, 160, "cancelled")]
    st = training._side_stats(sigs, b, "EURUSD", int(b.time[140]), atr, STEP)
    assert st["signals"] == 4 and st["filled"] == 3 and st["fillRate"] == 0.75
    assert st["slPips"] == 10.0 and st["slAtr"] == 2.0 and st["rrTp1"] == 2.0 and st["rrTarget"] == 3.0
    assert st["waitBars"] == 0.67  # 2, 0 and 0 bars from signal to entry
    assert st["holdHours"] == 1.5  # 8, 4 and 6 bars of 15 minutes
    assert st["killzoneShare"] == round(2 / 3, 4)
    assert st["buy"] == {"trades": 1, "winRate": 1.0} and st["sell"] == {"trades": 2, "winRate": 0.5}
    assert st["all"]["trades"] == 3 and st["statuses"]["cancelled"] == 1


def test_compare_runs_both_strategies_on_the_same_closed_candles(store, monkeypatch):
    b = bars()
    monkeypatch.setattr(training, "history", lambda inst, tf, n=None: b)
    monkeypatch.setattr(training, "htf_alignment", lambda *a, **k: None)
    seen = []

    def fake_signals(bs, p, r=None, align=None, one_position=True, symbol=None):
        seen.append((p.method, len(bs), int(bs.time[-1]), symbol))
        if p.method == "institutional":
            return [sig(1, 100, 100, 120, "win", 2.0), sig(-1, 300, 300, 310, "loss", -1.0)]
        return [sig(1, 95, 97, 130, "win", 1.2, kind="BOS"), sig(1, 290, 292, 305, "loss", -1.0, kind="CHoCH"),
                sig(-1, 400, None, 410, "cancelled", kind="BOS")]
    monkeypatch.setattr(training, "signals", fake_signals)
    live_t = int(b.time[100])
    real_live = training._live_rows

    def live_rows(where="", args=(), method="smc"):  # the journal recorded the first institutional trade live
        if method != "institutional":
            return real_live(where, args, method)
        return [{"symbol": "EURUSD", "tf": "15m", "created_t": live_t, "direction": 1, "status": "open", "r": None,
                 "entry": 1.1, "stop": 1.099, "target": 1.103, "tp1": 1.102, "method": "institutional"}]
    monkeypatch.setattr(training, "_live_rows", live_rows)

    d = training.compare("EURUSD", "15m")
    assert {m for m, *_ in seen} == {"smc", "institutional"}
    assert len({(n, t) for _, n, t, _ in seen}) == 1 and seen[0][3] == "EURUSD"  # the same candles for both
    assert d["bars"] == len(b) and len(d["candles"]) == len(b)
    assert d["smc"]["stats"]["filled"] == 2 and d["smc"]["stats"]["statuses"]["cancelled"] == 1
    assert d["institutional"]["stats"]["all"]["trades"] == 2  # statistics: the simulation, not the live row
    inst = d["institutional"]["trades"]
    assert [x["live"] for x in inst] == [True, False]  # the live row replaced its re-simulated twin
    assert inst[0]["meet"]["kind"] == "same"  # and keeps where the twin met the old strategy
    assert d["meetings"]["institutional"]["opposite"] == 1 and d["meetings"]["opposedPairs"] == 1
    assert [x["strategy"] for x in d["journal"]].count("smc") == 3 and len(d["journal"]) == 5
    assert d["journal"][0]["created_t"] >= d["journal"][-1]["created_t"]  # newest first
    assert d["smc"]["breaks"] is not None and d["institutional"]["breaks"] == []
    assert d["institutional"]["liveStats"]["open"] == 1


def test_compare_only_where_the_new_strategy_trades(store):
    with pytest.raises(training.LabInvalid):
        training.compare("AAPL", "15m")
    with pytest.raises(training.LabInvalid):
        training.compare("EURUSD", "1h")
