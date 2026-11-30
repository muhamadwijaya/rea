"""Which trading strategy SHARX follows (Pengaturan → Strategi): "smc" = STRATEGI LAMA (the SMC rule, training.py),
"institutional" = STRATEGI BARU (the techniques of karidasd/forex-institutional-scalper, institutional.py) or "ai" =
STRATEGI AI (SHARX's own high-probability setups behind an 80 % win-rate gate, evolved per asset by the training and
by JARVIS, ai_strategy.py).

The new strategy exists for its own instruments only (28 forex pairs, gold, silver) and trains on 15-minute bars, as in
that repository; every other asset and timeframe keeps the SMC strategy. STRATEGI AI covers every asset and timeframe. Each strategy keeps its own learned
settings, journal and evidence, so switching back and forth loses nothing. The choice is stored in the app's data
folder (strategy.json), written atomically."""

from __future__ import annotations

import json
import logging
import os
import threading

from . import institutional, paths
from .errors import EngineError

log = logging.getLogger("smc.strategy")

CHOICES = {"smc": "STRATEGI LAMA · SMC", "institutional": "STRATEGI BARU · INSTITUSIONAL", "ai": "STRATEGI AI · JARVIS"}
DEFAULT = "smc"
INSTITUTIONAL_TF = "15m"  # the repository's backtester trades M15

_lock = threading.Lock()
_value: str | None = None


class InvalidStrategy(EngineError):
    status = 400
    code = "invalid_argument"


def _file():
    return paths.data_dir() / "strategy.json"


def current() -> str:
    global _value
    with _lock:
        if _value is None:
            try:
                raw = json.loads(_file().read_text(encoding="utf-8")).get("strategy")
            except FileNotFoundError:
                raw = None
            except (OSError, ValueError, AttributeError) as exc:
                log.warning("strategy setting unreadable, using %s: %s", DEFAULT, exc)
                raw = None
            _value = raw if raw in CHOICES else DEFAULT
        return _value


def forget() -> None:
    """Read the stored choice again on next use (tests, a changed data folder)."""
    global _value
    with _lock:
        _value = None


def set_current(value: str) -> dict:
    global _value
    if value not in CHOICES:
        raise InvalidStrategy(f"Strategi harus salah satu dari: {', '.join(CHOICES)}.")
    with _lock:
        target = _file()
        tmp = target.with_suffix(".json.tmp")
        tmp.write_text(json.dumps({"strategy": value}), encoding="utf-8")
        os.replace(tmp, target)
        _value = value
    log.info("strategy set to %s", value)
    return status()


def method_for(symbol: str, tf: str) -> str:
    """The strategy a pair trades with: "ai" when STRATEGI AI is chosen (every pair); "institutional" when it is
    chosen and covers the pair; else "smc"."""
    if current() == "ai":
        return "ai"
    if tf == INSTITUTIONAL_TF and institutional.supported(symbol) and current() == "institutional":
        return "institutional"
    return "smc"


def covers(symbol: str) -> bool:
    return institutional.supported(symbol)


def status() -> dict:
    return {"strategy": current(), "choices": [{"key": k, "label": v} for k, v in CHOICES.items()],
            "institutional": {"symbols": list(institutional.SYMBOLS), "tf": INSTITUTIONAL_TF, "source": institutional.SOURCE}}
