"""STRATEGI AI (ai_strategy.py + training method "ai"): its setups, costs, the 80 % gate on two unseen parts of the
history, the live guard that pauses a pair whose live trades fall below 80 %, and how the training journals and
evolves it (synthetic bars, no network)."""

import json
from datetime import datetime, timezone
from types import SimpleNamespace

import numpy as np
import pytest

from app import ai_strategy, strategy, training
from app.market_data import Bars

MONDAY = int(datetime(2025, 1, 6, tzinfo=timezone.utc).timestamp())


@pytest.fixture
def store(tmp_path, monkeypatch):
    monkeypatch.setenv("SHARX_DATA_DIR", str(tmp_path))
    monkeypatch.setattr(training, "_market_of", lambda symbol: "forex")
    strategy.forget()
    training.reset_state()
    yield tmp_path
    training.reset_state()
    strategy.forget()


def uptrend(n=1200, seed=4, drift=0.0006, sd=0.0012, step=3600):
    """An hourly series drifting up with noise: RSI(2) dips inside an uptrend."""
    rng = np.random.default_rng(seed)
    c = 1.10 * np.exp(np.cumsum(drift + rng.normal(0, sd, n)))
    o = np.r_[c[0], c[:-1]]
    wick = np.abs(rng.normal(0, sd * 0.6, n)) * c
    t = (MONDAY + step * np.arange(n)).astype(np.int64)
    return Bars(t, o, np.maximum(o, c) + wick, np.minimum(o, c) - wick, c, np.zeros(n), 0.0)


def test_setups_follow_the_trend_and_never_look_ahead():
    b = uptrend()
    every = ai_strategy.setups(b.open, b.high, b.low, b.close, "RSI2", 10.0, 0.2)
    assert every and all(d == 1 for _, d, *_ in every)  # an uptrend: buys only
    for i, d, limit, atr, why in every[:5]:
        assert limit == pytest.approx(b.close[i] - 0.2 * atr) and "RSI(2)" in why
    k = every[len(every) // 2][0] + 1  # the same setups from the bars up to there: nothing changes with later bars
    head = ai_strategy.setups(b.open[:k], b.high[:k], b.low[:k], b.close[:k], "RSI2", 10.0, 0.2)
    assert [x[:2] for x in head] == [x[:2] for x in every if x[0] < k]
    flipped = Bars(b.time, 2.4 - b.open, 2.4 - b.low, 2.4 - b.high, 2.4 - b.close, b.volume, 0.0)
    down = ai_strategy.setups(flipped.open, flipped.high, flipped.low, flipped.close, "RSI2", 10.0, 0.2)
    assert down and all(d == -1 for _, d, *_ in down)
    for trigger in ai_strategy.SETUPS:  # every setup runs; "side" keeps one direction
        ai_strategy.setups(b.open, b.high, b.low, b.close, trigger, 2.0 if trigger == "BAND" else 10.0, 0.2)
    assert ai_strategy.setups(b.open, b.high, b.low, b.close, "RSI2", 10.0, 0.2, side="short") == []


def test_costs_by_market():
    assert ai_strategy.cost("EURUSD", "forex", 1.1) == pytest.approx(0.0001)
    assert ai_strategy.cost("GBPJPY", "forex", 190.0) == pytest.approx(0.018)
    assert ai_strategy.cost("XAUUSD", "commodities", 2300) == 0.30
    assert ai_strategy.cost("BBCA", "idx", 10000) == pytest.approx(35.0)
    assert ai_strategy.cost("BTCUSD", "crypto", 60000) == pytest.approx(60.0)


def test_targets_and_stops_count_from_the_price_paid_and_r_is_after_costs():
    p = training.ai_params("1h")
    b = uptrend()
    sigs = training.ai_signals(b, p, "EURUSD")
    assert sigs and {s.status for s in sigs} <= {"win", "loss", "timeout", "cancelled", "pending", "open"}
    fee = ai_strategy.cost("EURUSD", "forex", 1.1)
    for s in sigs:
        paid = s.entry + s.direction * fee
        risk = abs(paid - s.stop)
        assert abs(s.target - paid) == pytest.approx(risk * p.tp_atr / p.sl_atr, rel=1e-6)
        if s.status == "win":
            assert s.r == pytest.approx(p.tp_atr / p.sl_atr, abs=1e-3)
        elif s.status == "loss":
            assert s.r == pytest.approx(-1.0, abs=1e-3)
    opened = [s for s in sigs if s.opened is not None]
    for a, b2 in zip(opened, opened[1:]):  # one position at a time
        assert b2.opened > (a.closed if a.closed is not None else 1e18) or b2.status == "cancelled"


def test_a_target_that_would_mostly_pay_costs_is_not_traded():
    b = uptrend()
    cheap = training.ai_signals(b, training.ai_params("1h"), "EURUSD")
    dear = training.ai_signals(b, training.ai_params("1h"), "BBCA")  # 0.35 % per round trip on an hourly 1.2 % ATR
    assert len(dear) < len(cheap)


def gate_record(trades, wins, exp=0.05):
    return {"trades": trades, "wins": wins, "expectancyR": exp}


@pytest.mark.parametrize("test,valid,ok", [
    (gate_record(20, 18), gate_record(8, 7), True),
    (gate_record(20, 15), gate_record(8, 7), False),        # 75 % on the test part
    (gate_record(9, 9), gate_record(8, 8), False),          # too few test trades
    (gate_record(20, 18, -0.01), gate_record(8, 7), False),  # negative after costs
    (gate_record(20, 18), gate_record(8, 6), False),        # the validation part below 80 %
    (gate_record(20, 18), gate_record(4, 4), False),        # too few validation trades
    (gate_record(20, 18), None, False),
])
def test_the_gate_needs_80_percent_on_both_unseen_parts(test, valid, ok):
    low = training.wilson_low(test["wins"], test["trades"])
    assert ai_strategy.gate(test, valid, low) is ok


def report(test, valid):
    return {"inSample": gate_record(40, 30), "validation": valid, "outOfSample": {**test, "winRate": test["wins"] / test["trades"]}}


def test_evidence_qualifies_only_behind_the_gate_and_the_live_guard_pauses(store):
    strategy.set_current("ai")
    p = training.replace(training.ai_params("1h"), trigger="BAND", trig=2.0)
    training._params["ai"][("EURUSD", "1h")] = (3, p, report(gate_record(20, 18), gate_record(8, 7)))
    ev = training.evidence("EURUSD", "1h")
    assert ev["method"] == "ai" and ev["qualified"] and ev["passed"] and not ev["paused"] and ev["gate"] == 0.80
    training._params["ai"][("GBPUSD", "1h")] = (1, p, report(gate_record(20, 15), gate_record(8, 7)))
    assert not training.evidence("GBPUSD", "1h")["qualified"]
    # live: 10 traded trades of version 3, 7 wins (70 %): paused, and due for re-tuning at once
    with training._db_lock:
        db = training._db("ai")
        for k in range(10):
            db.execute("INSERT INTO signals (id, symbol, tf, version, status, r, qualified, closed_t) VALUES (?,?,?,?,?,?,?,?)",
                       (f"x{k}", "EURUSD", "1h", 3, "win" if k < 7 else "loss", 0.2 if k < 7 else -1.0, 1, MONDAY + k))
        db.commit()
    training._ai_live["at"] = 0.0
    ev = training.evidence("EURUSD", "1h")
    assert ev["paused"] and ev["passed"] and not ev["qualified"] and ev["liveGuard"]["winRate"] == 0.7
    assert training._due(("EURUSD", "1h"), {("EURUSD", "1h"): 0}, {"basis": training.basis_of("ai")}, 10 ** 9, "ai")
    # a new version starts its own live record
    training._params["ai"][("EURUSD", "1h")] = (4, p, report(gate_record(20, 18), gate_record(8, 7)))
    assert training.evidence("EURUSD", "1h")["qualified"]


def test_ai_covers_every_asset_and_timeframe_and_keeps_its_own_records(store):
    assert strategy.method_for("AAPL", "1d") == "smc"
    strategy.set_current("ai")
    assert strategy.method_for("AAPL", "1d") == "ai" and strategy.method_for("EURUSD", "15m") == "ai"
    assert training._in_use("@forex", "1h", "ai") and not training._in_use("@forex", "1h", "smc")
    p = training.ai_params("4h")
    assert p.follows_rule and training.default_for("ai", "4h") == p and p.hold == training.AI_HOLD["4h"]
    assert training.Params(**json.loads(p.key())) == p  # stored and read back
    assert [training.grid_size("1h", lv, "ai") for lv in (0, 1, 2)] == [24, 54, 54]
    assert all(q.follows_rule and q.method == "ai" for q in training._grid("1h", 1, "ai"))
    assert training.store_of(p) == "ai" and training.DB_FILES["ai"] == "training-ai.db"


def test_the_tuner_chooses_on_validation_and_reports_the_unseen_test(store):
    b = uptrend(n=1600)
    best, rep, cur = training.tune(b, "1h", training.ai_params("1h"), None, 0, "EURUSD")
    assert set(rep) >= {"inSample", "validation", "outOfSample"} and best.method == "ai"
    split = b.time[0] + (b.time[-1] - b.time[0]) * training.AI_SPLIT[1]
    test = [s for s in training.signals(b, best, None, None, symbol="EURUSD") if b.time[s.created] >= split]
    assert rep["outOfSample"]["trades"] == training.metrics(test)["trades"]


def test_the_journal_records_ai_trades_on_closed_bars_with_r_after_costs(store, monkeypatch):
    strategy.set_current("ai")
    monkeypatch.setattr(training, "htf_alignment", lambda *a, **k: None)
    monkeypatch.setattr(training.newsctx, "score", lambda symbol: None)
    inst = SimpleNamespace(symbol="EURUSD", market="forex")
    b = uptrend(n=900)
    with training._db_lock:
        training._since("EURUSD", "1h", 0, "ai")
    training.track(inst, "1h", b)
    rows = training._live_rows(method="ai")
    assert rows and all(r["method"] == "ai" and r["kind"] in ai_strategy.SETUPS for r in rows)
    assert all(r["created_t"] < int(b.time[-1]) for r in rows)  # the forming bar (the last one) is not read
    fee = ai_strategy.cost("EURUSD", "forex", 1.1)
    for r in rows:
        if r["status"] == "win":
            paid = r["entry"] + r["direction"] * fee
            assert r["r"] == pytest.approx(abs(r["target"] - paid) / abs(paid - r["stop"]), abs=2e-3)


def test_board_and_evolution(store, monkeypatch):
    strategy.set_current("ai")
    monkeypatch.setattr(training, "htf_alignment", lambda *a, **k: None)
    bars = uptrend(n=1600)
    monkeypatch.setattr(training, "history", lambda inst, tf, *a, **k: bars)
    p = training.replace(training.ai_params("1h"), trigger="BAND", trig=2.0)
    training._params["ai"][("EURUSD", "1h")] = (2, p, report(gate_record(20, 18), gate_record(8, 7)))
    training._params["ai"][("GBPUSD", "1h")] = (1, p, report(gate_record(20, 15), gate_record(8, 7)))
    board = training.ai_board()
    assert board["active"] and board["counts"] == {"aktif": 1, "dijeda": 0, "belajar": 1}
    assert [x["status"] for x in board["pairs"]] == ["aktif", "belajar"] and board["gate"]["winRate"] == 0.80
    out = training.ai_evolve("GBPUSD", "1h")
    (r,) = out["results"]
    assert r["symbol"] == "GBPUSD" and r["tf"] == "1h" and r["before"]["version"] == 1 and "result" in r
    assert set(out["counts"]) == {"aktif", "dijeda", "belajar"}
    assert training._evals["ai"].get(("GBPUSD", "1h")) is not None  # evaluated on the full history
    short = Bars(bars.time[:100], bars.open[:100], bars.high[:100], bars.low[:100], bars.close[:100], bars.volume[:100], 0.0)
    monkeypatch.setattr(training, "history", lambda inst, tf, *a, **k: short)
    assert training.ai_evolve("GBPUSD", "1h")["results"][0]["result"] == "data belum cukup"
