"""Record market data for tools/institutional_diff.py: bars loaded with SHARX's own Yahoo loader, saved as .npz.

usage (from engine/):  .venv/bin/python tools/institutional_fixtures.py . <empty output folder>

Saves <SYMBOL>_<tf>.npz: 1h of the 28 pairs and the metals (currency strength); 1d, 1w, 4h, 5m, 1m of ten symbols; and
long histories 15m_hist, 1h_hist, 5m_hist (60 days) and 1m_hist (7 days) of those ten. Test data only: not shipped.
"""
import sys

import numpy as np

sys.path.insert(0, sys.argv[1])
from app import institutional, instruments, market_data  # noqa: E402

out = sys.argv[2]
DEEP = ["EURUSD", "GBPUSD", "USDJPY", "XAUUSD", "GBPJPY", "AUDUSD", "EURJPY", "XAGUSD", "USDCAD", "NZDUSD"]
insts = {s: instruments.resolve(s) for s in institutional.SYMBOLS}


def save(symbol, tf, b):
    np.savez(f"{out}/{symbol}_{tf}.npz", time=b.time, open=b.open, high=b.high, low=b.low, close=b.close, volume=b.volume)
    print(tf, symbol, len(b), flush=True)


for tf, symbols in (("1h", list(insts)), ("1d", DEEP), ("1w", DEEP), ("4h", DEEP), ("5m", DEEP), ("1m", DEEP)):
    got = market_data.load_many([insts[s] for s in symbols], tf)
    for s in symbols:
        b = got.get(insts[s].symbol)
        if isinstance(b, market_data.Bars):
            save(s, tf, b)
        else:
            print(tf, s, "ERR", b, flush=True)
for tf in ("15m", "1h", "5m", "1m"):
    got = market_data.history_many([insts[s] for s in DEEP], tf)
    for s in DEEP:
        b = got.get(insts[s].symbol)
        if isinstance(b, market_data.Bars):
            save(s, tf + "_hist", b)
        else:
            print(tf, "hist", s, "ERR", b, flush=True)
print("DONE", flush=True)
