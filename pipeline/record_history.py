"""Saves the ranked picks of a feed, so evaluate_ranking.py can later check how they did.

    python record_history.py --feed out/daily_suggestions.json --dir history/

Writes picks/<asOf>_<market>.csv for each market in the feed. A market whose file already exists
for that date is skipped: the twice-daily feed republishes the market that hasn't closed again.
Ranks are across both stock markets together; crypto is ranked on the phone and isn't recorded.
"""
from __future__ import annotations

import argparse
import csv
import json
import logging
import sys
from pathlib import Path

from stockfeed import ranking

FIELDS = [
    "as_of", "market", "rank", "symbol", "ticker", "actionable", "score", "points",
    "risk_reward", "upside_pct", "entry", "stop", "target", "setup", "shariah", "horizon",
]

log = logging.getLogger("record_history")


def record(document: dict, out_dir: Path) -> list[Path]:
    suggestions = [s for s in document.get("suggestions", []) if s.get("ticker")]
    ranks = ranking.rank(suggestions)
    written = []
    for market, info in document.get("markets", {}).items():
        as_of = info.get("asOf")
        rows = [s for s in suggestions if s["assetClass"] == market]
        if not as_of or not rows:
            continue
        path = out_dir / "picks" / f"{as_of}_{market}.csv"
        if path.exists():
            log.info("%s exists: skipped", path.name)
            continue
        path.parent.mkdir(parents=True, exist_ok=True)
        rows.sort(key=lambda s: ranks[s["id"]].position)
        with path.open("w", newline="", encoding="utf-8") as f:
            w = csv.DictWriter(f, fieldnames=FIELDS)
            w.writeheader()
            for s in rows:
                r = ranks[s["id"]]
                w.writerow({
                    "as_of": s["generatedDate"],
                    "market": market,
                    "rank": r.position,
                    "symbol": s["symbol"],
                    "ticker": s["ticker"],
                    "actionable": int(r.actionable),
                    "score": r.score,
                    "points": round(r.points, 3),
                    "risk_reward": "" if r.risk_reward is None else round(r.risk_reward, 3),
                    "upside_pct": round(r.upside_percent, 2),
                    "entry": s["referencePrice"],
                    "stop": round(r.stop, 4),
                    "target": r.target,
                    "setup": s["setupType"],
                    "shariah": s["shariahStatus"],
                    "horizon": r.hold_days,
                })
        log.info("wrote %s (%d picks)", path, len(rows))
        written.append(path)
    return written


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--feed", type=Path, required=True)
    parser.add_argument("--dir", type=Path, required=True)
    args = parser.parse_args(argv)
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(message)s")
    record(json.loads(args.feed.read_text(encoding="utf-8")), args.dir)
    return 0


if __name__ == "__main__":
    sys.exit(main())
