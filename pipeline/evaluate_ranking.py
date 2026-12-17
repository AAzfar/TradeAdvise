"""Checks whether the watchlist ranking picks winners: do top ranks and buy setups do better?

Two modes:

    # Recorded picks (history/picks/*.csv, written by record_history.py after each feed).
    python evaluate_ranking.py --history history/ --out history/report.md

    # Backtest: rebuild the picks of the last N trading days from price history, then test them.
    python evaluate_ranking.py --backtest-days 60 --out out/backtest.md

    # Either mode can also write the buy-setup track record the app shows on the watchlist.
    python evaluate_ranking.py --backtest-days 250 --out out/backtest.md --track-record out/track_record.json

The backtest gives an answer today but is biased upward a little: it uses today's universe (top 200
Bursa counters, S&P 500 members) and today's Shariah list, so stocks that dropped out are missing.
The recorded history has no such bias, but needs weeks to build up.
"""
from __future__ import annotations

import argparse
from bisect import bisect_right
import csv
import json
import logging
import os
import sys
from dataclasses import replace
from datetime import date, datetime
from pathlib import Path
from zoneinfo import ZoneInfo

from stockfeed import feed, outcomes, ranking, shariah
from stockfeed import setup_analyzer as sa
from stockfeed.outcomes import Pick

HERE = Path(__file__).resolve().parent
log = logging.getLogger("evaluate_ranking")

NOTES = [
    f"Each pick is bought at its pick-date close, with the app's stop (support − {ranking.STOP_BUFFER_ATR:g} × ATR) and target "
    f"(resistance). Exits: the first level hit within {outcomes.HORIZON} trading days, otherwise that day's close.",
    f"Volume breakouts use their own plan: stop {sa.VOLUME_BREAKOUT_STOP_ATR:g} × ATR under the broken level, target "
    f"{sa.VOLUME_BREAKOUT_TARGET_R:g}R, exit after {sa.VOLUME_BREAKOUT_HOLD_DAYS} trading days.",
    "A day that touches both levels counts as stopped out; a gap through a level exits at the open.",
    "R = result ÷ planned risk. Avg R above 0 means the group made money on average.",
    "Ranks are across Bursa and US stocks together; crypto is ranked on the phone and not included.",
    "Not investment advice: past results of a rule-based ranking don't predict future ones.",
]


def load_history(history_dir: Path) -> list[Pick]:
    picks = []
    for path in sorted((history_dir / "picks").glob("*.csv")):
        with path.open(encoding="utf-8") as f:
            for row in csv.DictReader(f):
                picks.append(Pick(
                    as_of=date.fromisoformat(row["as_of"]),
                    market=row["market"],
                    symbol=row["symbol"],
                    ticker=row["ticker"],
                    rank=int(row["rank"]),
                    actionable=row["actionable"] == "1",
                    score=int(row["score"]),
                    entry=float(row["entry"]),
                    stop=float(row["stop"]),
                    target=float(row["target"]),
                    # Older files have no horizon column: their picks used the 10-day window.
                    horizon=int(row.get("horizon") or outcomes.HORIZON),
                    setup=row.get("setup") or "",
                ))
    return picks


def evaluate(picks: list[Pick], histories: dict[str, feed.PriceHistory]) -> tuple[list, int]:
    results, pending = [], 0
    for p in picks:
        h = histories.get(p.ticker)
        if h is None or not h.dates:
            continue
        o = outcomes.simulate(p, h.dates, h.candles)
        if o is None:
            continue
        if o.result == outcomes.PENDING:
            pending += 1
        else:
            results.append((p, o))
    return results, pending


def _truncate(h: feed.PriceHistory, day: date) -> feed.PriceHistory | None:
    """The history as it looked at the close of `day`; None if the stock didn't trade that day."""
    k = bisect_right(h.dates, day) - 1
    if k < 0 or h.dates[k] != day:
        return None
    return replace(h, candles=h.candles[: k + 1], dates=h.dates[: k + 1], last_bar_date=day,
                   dividends=[(d, a) for d, a in h.dividends if d <= day])


def backtest_picks(days: int) -> tuple[list[Pick], dict[str, feed.PriceHistory]]:
    from stockfeed import fetch  # needs yfinance

    sc_list = shariah.load_sc_lists(HERE / "data" / "bursa_shariah.csv", HERE / "data" / "bursa_shariah_extra.csv")
    my_universe = sorted(fetch.bursa_universe(), key=lambda i: i.rank_value, reverse=True)[: feed.TOP_N]
    us_universe = fetch.us_universe()
    histories = fetch.download_histories([i.ticker for i in my_universe + us_universe], period="2y")

    # Trading days: the last `days` dates on which either market traded, ending MAX_HORIZON days ago at
    # the latest so most picks can finish (later ones would only be pending).
    wait = outcomes.MAX_HORIZON
    all_dates = sorted({d for h in histories.values() for d in h.dates})
    test_days = all_dates[-(days + wait): -wait] if len(all_dates) > days + wait else []

    picks: list[Pick] = []
    latest: dict[str, list[dict]] = {}  # market -> its most recent day's suggestions
    for day in test_days:
        traded = {}
        cut = {t: c for t, h in histories.items() if (c := _truncate(h, day)) is not None}
        for market, universe in ((feed.MY_STOCK, my_universe), (feed.US_STOCK, us_universe)):
            if not any(i.ticker in cut for i in universe):
                continue
            insts = universe
            if market == feed.US_STOCK:
                insts = [replace(i, rank_value=cut[i.ticker].avg_traded_value if i.ticker in cut else 0.0) for i in universe]
            try:
                result = feed.build_market(market, insts, cut, sc_list)
            except feed.MarketError as e:
                log.info("%s %s skipped: %s", day, market, e)
                continue
            latest[market] = result.suggestions
            traded[market] = True
        if not traded:
            continue
        # Rank what the app would have shown that evening: both markets' latest suggestions.
        shown = [s for rows in latest.values() for s in rows]
        ranks = ranking.rank(shown)
        for s in shown:
            if s["assetClass"] not in traded:
                continue
            r = ranks[s["id"]]
            picks.append(Pick(day, s["assetClass"], s["symbol"], s["ticker"], r.position, r.actionable, r.score,
                              s["referencePrice"], r.stop, r.target, r.hold_days, s["setupType"]))
    log.info("backtest: %d days, %d picks", len(test_days), len(picks))
    return picks, histories


TRACK_RECORD_SCHEMA = 1


def track_record_json(results: list, source: str, trading_days: int, generated: datetime) -> dict:
    """What the app's watchlist shows: buy-setup results, one position per stock at a time."""
    tr = outcomes.track_record(results)
    return {
        "schemaVersion": TRACK_RECORD_SCHEMA,
        "generatedAt": generated.isoformat(timespec="seconds"),
        "source": source,
        "rule": {
            "stopBufferAtr": ranking.STOP_BUFFER_ATR,
            "minRiskReward": ranking.MIN_RISK_REWARD,
            "breakoutPenalty": ranking.BREAKOUT_PENALTY,
            "bursaBuySetupPenalty": ranking.BURSA_BUY_SETUP_PENALTY,
            "volumeBreakout": {
                "stopAtr": sa.VOLUME_BREAKOUT_STOP_ATR,
                "targetR": sa.VOLUME_BREAKOUT_TARGET_R,
                "holdDays": sa.VOLUME_BREAKOUT_HOLD_DAYS,
            },
        },
        "from": tr["from"].isoformat() if tr["from"] else None,
        "to": tr["to"].isoformat() if tr["to"] else None,
        "tradingDays": trading_days,
        "horizonDays": outcomes.HORIZON,
        "buySetups": tr["buySetups"],
        "byMarket": tr["byMarket"],
        "volumeBreakouts": tr["volumeBreakouts"],
        "includesCosts": False,
    }


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--history", type=Path, help="history directory with picks/*.csv")
    parser.add_argument("--backtest-days", type=int, default=0, help="rebuild and test the picks of the last N trading days")
    parser.add_argument("--out", type=Path, required=True, help="markdown report to write")
    parser.add_argument("--track-record", type=Path, help="also write the app's buy-setup track record (JSON)")
    args = parser.parse_args(argv)
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(message)s")

    if args.backtest_days > 0:
        picks, histories = backtest_picks(args.backtest_days)
        title = f"Ranking backtest: last {args.backtest_days} trading days"
        notes = NOTES + ["Backtest: today's universe and Shariah list, so delisted or demoted stocks are missing (a small upward bias)."]
    elif args.history:
        picks = load_history(args.history)
        if picks:
            from stockfeed import fetch  # needs yfinance
            histories = fetch.download_histories(sorted({p.ticker for p in picks}), period="1y")
        else:
            histories = {}
        first = min((p.as_of for p in picks), default=None)
        title = "Ranking check: recorded picks" + (f" since {first}" if first else "")
        notes = NOTES
    else:
        parser.error("give --history or --backtest-days")

    results, pending = evaluate(picks, histories)
    report = outcomes.render_markdown(title, outcomes.summarise(results), notes, pending)
    now = datetime.now(ZoneInfo("Asia/Kuala_Lumpur"))
    stamp = now.strftime("%Y-%m-%d %H:%M MYT")
    report += f"\nGenerated {stamp}.\n"
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(report, encoding="utf-8")
    print(report)
    if args.track_record:
        source = "backtest" if args.backtest_days > 0 else "recorded"
        days = args.backtest_days if args.backtest_days > 0 else len({p.as_of for p in picks})
        data = track_record_json(results, source, days, now)
        args.track_record.parent.mkdir(parents=True, exist_ok=True)
        args.track_record.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
        log.info("track record: %s", data["buySetups"])
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as f:
            f.write(report)
    return 0


if __name__ == "__main__":
    sys.exit(main())
