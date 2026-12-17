"""Builds daily_suggestions.json for Bursa Malaysia and US stocks.

    python build_feed.py --out out/daily_suggestions.json [--markets MY_STOCK US_STOCK]

Markets fail independently: a failed market is written with its error and no rows, and the app keeps
its cached rows for it. Exits 1 (and writes nothing) only when every requested market fails.
"""
from __future__ import annotations

import argparse
import json
import logging
import sys
from dataclasses import replace
from datetime import datetime, time, timedelta
from pathlib import Path
from zoneinfo import ZoneInfo

from stockfeed import feed, fetch, shariah

HERE = Path(__file__).resolve().parent
DEFAULT_SC_LIST = HERE / "data" / "bursa_shariah.csv"
DEFAULT_SC_EXTRA = HERE / "data" / "bursa_shariah_extra.csv"

# A bar dated today is only final after the close (plus a margin for the last prints).
SESSION_CLOSE = {
    feed.MY_STOCK: (ZoneInfo("Asia/Kuala_Lumpur"), time(17, 15)),
    feed.US_STOCK: (ZoneInfo("America/New_York"), time(16, 15)),
}

log = logging.getLogger("build_feed")


def drop_open_bar(history: feed.PriceHistory, market: str, now: datetime) -> feed.PriceHistory:
    tz, close = SESSION_CLOSE[market]
    local = now.astimezone(tz)
    if history.last_bar_date == local.date() and local.time() < close and len(history.candles) > 1:
        dates = history.dates[:-1]
        last = dates[-1] if dates else _previous_date(history, local.date())
        return replace(history, candles=history.candles[:-1], last_bar_date=last, dates=dates)
    return history


def _previous_date(history: feed.PriceHistory, today):
    # Exact previous trading date is not stored per candle; the card only needs "not today".
    d = today - timedelta(days=1)
    while d.weekday() >= 5:
        d -= timedelta(days=1)
    return d


def run_market(market: str, sc_list: shariah.ScList, now: datetime) -> feed.MarketResult:
    if market == feed.MY_STOCK:
        universe = fetch.bursa_universe()
        top = sorted(universe, key=lambda i: i.rank_value, reverse=True)[: feed.TOP_N]
        histories = fetch.download_histories([i.ticker for i in top])
    else:
        universe = fetch.us_universe()
        histories = fetch.download_histories([i.ticker for i in universe])
        # No market caps in the S&P list: rank by 50-day average traded value instead.
        for inst in universe:
            h = histories.get(inst.ticker)
            inst.rank_value = h.avg_traded_value if h else 0.0
    histories = {t: drop_open_bar(h, market, now) for t, h in histories.items()}
    return feed.build_market(market, universe, histories, sc_list)


def tag_valuations(result: feed.MarketResult) -> None:
    """Adds the undervalued / value trap tags. Never blocks the feed: without data, rows stay untagged."""
    try:
        data = fetch.fundamentals([s["ticker"] for s in result.suggestions])
        tagged = feed.apply_valuations(result, data)
        log.info("%s: fundamentals for %d of %d, %d tagged", result.asset_class, len(data), len(result.suggestions), tagged)
    except Exception as e:
        log.warning("%s: no valuation tags: %s", result.asset_class, e)


def crypto_valuation(now: datetime):
    try:
        return fetch.crypto_metrics(now.date())
    except Exception as e:
        log.warning("no crypto valuation data: %s", e)
        return None


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--markets", nargs="+", default=[feed.MY_STOCK, feed.US_STOCK], choices=[feed.MY_STOCK, feed.US_STOCK])
    parser.add_argument("--sc-list", type=Path, default=DEFAULT_SC_LIST)
    parser.add_argument("--sc-extra", type=Path, default=DEFAULT_SC_EXTRA)
    args = parser.parse_args(argv)
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(message)s")

    sc_list = shariah.load_sc_lists(args.sc_list, args.sc_extra)
    if not sc_list.loaded:
        log.warning("SC Shariah list is empty (%s): Bursa uses the business-screen fallback", args.sc_list)

    now = datetime.now(ZoneInfo("UTC"))
    results, errors = [], {}
    for market in args.markets:
        try:
            result = run_market(market, sc_list, now)
            results.append(result)
            tag_valuations(result)
            log.info(
                "%s: %d suggestions (top %d, %d non-Shariah removed, %d without data)",
                market, len(result.suggestions), result.universe, result.excluded_non_shariah, result.failed,
            )
        except Exception as e:
            errors[market] = f"{type(e).__name__}: {e}"
            log.error("%s failed: %s", market, errors[market])

    if not results:
        log.error("every market failed; not writing a feed")
        return 1

    document = feed.assemble(results, errors, now, crypto_valuation(now))
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(document, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    log.info("wrote %s (%d suggestions)", args.out, len(document["suggestions"]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
