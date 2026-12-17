"""Offline tests for the ranking port, the outcome simulation and the history files.

The ranking cases mirror the app's PickRankerTest.kt, so the Kotlin and Python rankings stay in step.
"""
from __future__ import annotations

import csv
import sys
import tempfile
import unittest
from datetime import date, timedelta
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import record_history  # noqa: E402
from stockfeed import feed, outcomes, ranking  # noqa: E402
from stockfeed import setup_analyzer as sa  # noqa: E402
from stockfeed.outcomes import Pick  # noqa: E402


def suggestion(sid, asset_class="MY_STOCK", setup=sa.SETUP_PULLBACK, price=10.0, support=9.8, resistance=11.0,
               atr=0.4, sma20=9.9, sma50=9.5, volume=1.0, shariah="SHARIAH_COMPLIANT", warning=""):
    """Defaults: a clean uptrend pullback. Price 10, stop 9.8 − 0.5 × 0.4 = 9.6, target 11 → R:R 2.5."""
    return {
        "id": sid, "symbol": sid, "assetClass": asset_class, "setupType": setup, "referencePrice": price,
        "keySupport": support, "keyResistance": resistance, "atr": atr, "sma20": sma20, "sma50": sma50,
        "volumeRatio": volume, "shariahStatus": shariah, "riskWarning": warning,
    }


class RankingParity(unittest.TestCase):
    """Same cases as PickRankerTest.kt."""

    def test_score(self):
        self.assertEqual(2, ranking.score(suggestion("A")))
        self.assertEqual(3, ranking.score(suggestion("B", volume=1.5)))
        self.assertEqual(0, ranking.score(suggestion("C", support=8.0, sma50=10.5)))
        self.assertEqual(0, ranking.score(suggestion("D", atr=None, sma20=None, sma50=None, volume=None)))

    def test_clean_pullback_is_actionable(self):
        r = ranking.rank([suggestion("A")])["A"]
        self.assertTrue(r.actionable)
        self.assertAlmostEqual(2.5, r.risk_reward)
        self.assertAlmostEqual(10.0, r.upside_percent)
        self.assertEqual(1, r.position)

    def test_buy_setup_outranks_higher_scoring_range(self):
        ranks = ranking.rank([suggestion("RANGE", setup=sa.SETUP_RANGE, volume=2.0), suggestion("BUY")])
        self.assertFalse(ranks["RANGE"].actionable)
        self.assertGreater(ranks["RANGE"].points, ranks["BUY"].points)
        self.assertEqual((1, 2), (ranks["BUY"].position, ranks["RANGE"].position))

    def test_reward_below_minimum_is_not_actionable(self):
        self.assertFalse(ranking.rank([suggestion("A", resistance=10.4)])["A"].actionable)

    def test_rr_cap(self):
        ranks = ranking.rank([
            suggestion("THIN", setup=sa.SETUP_RANGE, support=9.99, atr=0.01, resistance=20.0, sma50=10.5),
            suggestion("SOLID", setup=sa.SETUP_RANGE, volume=2.0),
        ])
        self.assertEqual(1, ranks["SOLID"].position)

    def test_projected_target_and_shariah(self):
        ranks = ranking.rank([
            suggestion("PLAIN", shariah="UNVERIFIED"),
            suggestion("PROJ", shariah="UNVERIFIED", warning="At range highs: resistance is projected (3 × ATR), not tested."),
            suggestion("HALAL"),
        ])
        self.assertTrue(ranks["PROJ"].target_projected)
        self.assertEqual(["HALAL", "PLAIN", "PROJ"], sorted(ranks, key=lambda k: ranks[k].position))

    def test_breakouts_rank_below_other_buy_setups(self):
        # Same levels and score; "BRK" sorts first alphabetically, so only the penalty puts it second.
        ranks = ranking.rank([suggestion("BRK", setup=sa.SETUP_BREAKOUT), suggestion("PUL")])
        self.assertTrue(ranks["BRK"].actionable)
        self.assertEqual(1, ranks["PUL"].position)
        self.assertAlmostEqual(ranking.BREAKOUT_PENALTY, ranks["PUL"].points - ranks["BRK"].points)

    def test_volume_breakout_plan_and_rank(self):
        # Broken level 10, ATR 0.4: stop 9.6, entry 10.2, target 10.2 + 3 × 0.6 = 12.0. Downtrend and a Bursa
        # stock: neither stops it, and it still ranks above a better-scoring pullback.
        vb = suggestion("VB", setup=sa.SETUP_VOLUME_BREAKOUT, price=10.2, support=10.0, resistance=12.0, sma20=10.5, sma50=11.0)
        ranks = ranking.rank([vb, suggestion("PUL", "US_STOCK", volume=2.0)])
        r = ranks["VB"]
        self.assertTrue(r.actionable)
        self.assertAlmostEqual(9.6, r.stop)
        self.assertAlmostEqual(3.0, r.risk_reward)
        self.assertEqual((True, 20), (r.volume_breakout, r.hold_days))
        self.assertEqual((1, 2), (r.position, ranks["PUL"].position))
        self.assertEqual((False, 10), (ranks["PUL"].volume_breakout, ranks["PUL"].hold_days))
        # A volume breakout that isn't a buy (non-Shariah here) gets no head start.
        ranks = ranking.rank([{**vb, "shariahStatus": "NON_SHARIAH"}, suggestion("PUL")])
        self.assertEqual(1, ranks["PUL"].position)

    def test_bursa_buy_setups_rank_below_us_ones_but_above_waits(self):
        ranks = ranking.rank([
            suggestion("MY-BUY"),
            suggestion("US-BUY", "US_STOCK"),
            suggestion("US-WAIT", "US_STOCK", resistance=10.4),
        ])
        self.assertEqual(["US-BUY", "MY-BUY", "US-WAIT"], sorted(ranks, key=lambda k: ranks[k].position))
        self.assertAlmostEqual(ranking.BURSA_BUY_SETUP_PENALTY, ranks["US-BUY"].points - ranks["MY-BUY"].points)

    def test_minimum_risk_reward_boundary(self):
        # Stop 9.6, risk 0.4: target 10.6 is exactly 1:1.5; 10.58 is just under.
        self.assertTrue(ranking.is_buy_setup(suggestion("A", resistance=10.6)))
        self.assertFalse(ranking.is_buy_setup(suggestion("B", resistance=10.58)))

    def test_trend_and_stop_distance_rules(self):
        # Price above SMA50 but SMA20 below it: no uptrend.
        self.assertFalse(ranking.is_buy_setup(suggestion("A", sma20=9.4)))
        # Stop 3.1 ATR away.
        self.assertFalse(ranking.is_buy_setup(suggestion("B", support=8.86, atr=0.4, resistance=20.0)))
        self.assertFalse(ranking.is_buy_setup(suggestion("C", shariah="NON_SHARIAH")))

    def test_ticks(self):
        self.assertEqual(9.69, ranking.round_down(9.699, "MY_STOCK"))
        self.assertEqual(0.95, ranking.round_down(0.954, "MY_STOCK"))
        self.assertEqual(0.955, ranking.round_down(0.957, "MY_STOCK"))
        self.assertEqual(17.58, ranking.round_down(17.59, "MY_STOCK"))
        self.assertEqual(237.61, ranking.round_nearest(237.6050, "US_STOCK"))
        self.assertEqual(0.043791, ranking.round_down(0.0437912, "CRYPTO"))  # five significant figures


def bars(*ohlc, start=date(2026, 12, 1)):
    dates = [start + timedelta(days=i + 1) for i in range(len(ohlc))]
    return dates, [sa.Candle(o, h, l, c, 100.0) for o, h, l, c in ohlc]


PICK = Pick(date(2026, 12, 1), "MY_STOCK", "X", "X.KL", 1, True, 2, entry=10.0, stop=9.5, target=11.0)


class Outcomes(unittest.TestCase):
    def test_target_and_stop(self):
        o = outcomes.simulate(PICK, *bars((10, 10.5, 9.8, 10.2), (10.3, 11.2, 10.1, 11.0)))
        self.assertEqual((outcomes.TARGET, 2.0, 2), (o.result, o.r, o.bars))
        o = outcomes.simulate(PICK, *bars((10, 10.2, 9.4, 9.6)))
        self.assertEqual((outcomes.STOP, -1.0), (o.result, o.r))

    def test_gaps_and_both_levels(self):
        self.assertAlmostEqual(-1.6, outcomes.simulate(PICK, *bars((9.2, 9.6, 9.0, 9.3))).r)
        self.assertAlmostEqual(2.8, outcomes.simulate(PICK, *bars((11.4, 11.8, 11.2, 11.5))).r)
        self.assertEqual(outcomes.STOP, outcomes.simulate(PICK, *bars((10, 11.5, 9.0, 10))).result)

    def test_ignores_bars_on_or_before_pick_date(self):
        dates, cs = bars((10, 10.2, 9.0, 9.1), start=date(2026, 11, 30))  # dated 1 Dec = pick date
        self.assertEqual(outcomes.PENDING, outcomes.simulate(PICK, dates, cs).result)

    def test_timeout_and_pending(self):
        flat = [(10, 10.3, 9.8, 10.1)] * outcomes.HORIZON
        o = outcomes.simulate(PICK, *bars(*flat))
        self.assertEqual(outcomes.TIMEOUT, o.result)
        self.assertAlmostEqual(0.2, o.r)
        self.assertEqual(outcomes.PENDING, outcomes.simulate(PICK, *bars(*flat[:3])).result)

    def test_volume_breakouts_hold_for_their_own_horizon(self):
        flat = [(10, 10.3, 9.8, 10.1)] * outcomes.HORIZON
        vb = Pick(date(2026, 12, 1), "MY_STOCK", "Y", "Y.KL", 1, True, 2, 10.0, 9.5, 11.5,
                  horizon=sa.VOLUME_BREAKOUT_HOLD_DAYS, setup=sa.SETUP_VOLUME_BREAKOUT)
        self.assertEqual(outcomes.PENDING, outcomes.simulate(vb, *bars(*flat)).result)
        o = outcomes.simulate(vb, *bars(*flat * 2))
        self.assertEqual((outcomes.TIMEOUT, 20), (o.result, o.bars))
        tr = outcomes.track_record([(vb, o), (PICK, outcomes.simulate(PICK, *bars(*flat)))])
        self.assertEqual((2, 1), (tr["buySetups"]["trades"], tr["volumeBreakouts"]["trades"]))

    def test_no_risk_is_untestable(self):
        self.assertIsNone(outcomes.simulate(Pick(date(2026, 12, 1), "MY_STOCK", "X", "X", 1, True, 2, 9.0, 9.5, 11.0), *bars()))

    def test_summary_and_verdict(self):
        win, loss = outcomes.Outcome(outcomes.TARGET, 2.0, 3), outcomes.Outcome(outcomes.STOP, -1.0, 2)
        top = Pick(date(2026, 12, 1), "MY_STOCK", "A", "A", 1, True, 2, 10, 9.5, 11)
        low = Pick(date(2026, 12, 1), "US_STOCK", "B", "B", 150, False, 1, 10, 9.5, 11)
        rows = outcomes.summarise([(top, win), (top, win), (low, loss)])
        by = {g.label: g for g in rows}
        self.assertEqual(3, by["All picks"].n)
        self.assertAlmostEqual(1.0, by["All picks"].avg_r)
        self.assertAlmostEqual(2.0, by["Buy setups"].avg_r)
        self.assertAlmostEqual(-1.0, by["Rank 101+"].avg_r)
        self.assertNotIn("Rank 11-25", by)  # empty groups are left out
        text = outcomes.verdict(rows)
        self.assertIn("Buy setups averaged +2.00R", text)
        self.assertIn("better than the rest", text)
        md = outcomes.render_markdown("T", rows, ["note"], pending=4)
        self.assertIn("| Buy setups | 2 | 100% | 0% | 0% | +2.00 | +4.0 |", md)
        self.assertIn("4 picks are still within", md)


    def test_exit_dates(self):
        dates, cs = bars((10, 10.5, 9.8, 10.2), (10.3, 11.2, 10.1, 11.0))
        self.assertEqual(dates[1], outcomes.simulate(PICK, dates, cs).exit_date)
        dates, cs = bars(*[(10, 10.3, 9.8, 10.1)] * outcomes.HORIZON)
        self.assertEqual(dates[-1], outcomes.simulate(PICK, dates, cs).exit_date)
        self.assertIsNone(outcomes.simulate(PICK, *bars((10, 10.3, 9.8, 10.1))).exit_date)

    def test_track_record_holds_one_position_per_stock(self):
        def pick(day, ticker, market="MY_STOCK", actionable=True):
            return Pick(date(2026, 12, day), market, ticker, ticker, 1, actionable, 2, 10, 9.5, 11)

        def out(r, exit_day):
            return outcomes.Outcome(outcomes.TARGET if r > 0 else outcomes.STOP, r, 1, date(2026, 12, exit_day))

        results = [
            (pick(1, "A"), out(2.0, 5)),
            (pick(3, "A"), out(-1.0, 4)),  # A is still held until the 5th: skipped
            (pick(5, "A"), out(-1.0, 6)),  # bought the day it exits: still held, skipped
            (pick(6, "A"), out(-1.0, 8)),  # free again
            (pick(2, "B", "US_STOCK"), out(2.0, 3)),
            (pick(2, "C", actionable=False), out(-1.0, 3)),  # not a buy setup: left out
        ]
        tr = outcomes.track_record(results)
        self.assertEqual(3, tr["buySetups"]["trades"])
        self.assertAlmostEqual(1.0, tr["buySetups"]["avgR"])
        self.assertAlmostEqual(66.7, tr["buySetups"]["winRatePercent"])
        self.assertEqual({"MY_STOCK": 2, "US_STOCK": 1}, {m: s["trades"] for m, s in tr["byMarket"].items()})
        self.assertEqual((date(2026, 12, 1), date(2026, 12, 6)), (tr["from"], tr["to"]))
        self.assertIsNone(outcomes.track_record([])["buySetups"])

    def test_track_record_json(self):
        import evaluate_ranking
        from datetime import datetime

        p = Pick(date(2026, 12, 1), "MY_STOCK", "A", "A", 1, True, 2, 10, 9.5, 11)
        data = evaluate_ranking.track_record_json(
            [(p, outcomes.Outcome(outcomes.TARGET, 2.0, 3, date(2026, 12, 4)))], "backtest", 250, datetime(2026, 12, 19, 10, 0))
        self.assertEqual(1, data["schemaVersion"])
        self.assertEqual("2026-12-01", data["from"])
        self.assertEqual({"stopBufferAtr": 0.5, "minRiskReward": 1.5, "breakoutPenalty": 2.0, "bursaBuySetupPenalty": 2.0,
                          "volumeBreakout": {"stopAtr": 1.0, "targetR": 3.0, "holdDays": 20}}, data["rule"])
        self.assertIsNone(data["volumeBreakouts"])
        self.assertFalse(data["includesCosts"])
        self.assertEqual(1, data["buySetups"]["trades"])


class History(unittest.TestCase):
    def test_writes_one_file_per_market_and_date_once(self):
        doc = {
            "markets": {"MY_STOCK": {"asOf": "2026-12-15"}, "US_STOCK": {"asOf": "2026-12-14"}},
            "suggestions": [
                {**suggestion("MY-1", resistance=10.4), "ticker": "1.KL", "generatedDate": "2026-12-15"},
                {**suggestion("MY-2"), "ticker": "2.KL", "generatedDate": "2026-12-15"},
                {**suggestion("US-A", "US_STOCK"), "ticker": "A", "generatedDate": "2026-12-14"},
            ],
        }
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            written = record_history.record(doc, out)
            self.assertEqual({"2026-12-15_MY_STOCK.csv", "2026-12-14_US_STOCK.csv"}, {p.name for p in written})
            with (out / "picks" / "2026-12-15_MY_STOCK.csv").open(encoding="utf-8") as f:
                rows = list(csv.DictReader(f))
            self.assertEqual(["MY-2", "MY-1"], [r["symbol"] for r in rows])  # sorted by rank
            self.assertEqual(["1", "0"], [r["actionable"] for r in rows])
            self.assertEqual("9.6", rows[0]["stop"])
            self.assertEqual("10", rows[0]["horizon"])
            # The next run republishes the same dates: nothing new.
            self.assertEqual([], record_history.record(doc, out))


class FeedFields(unittest.TestCase):
    def test_feed_carries_ticker_last_bar_and_dates(self):
        cs = [sa.Candle(10, 10.5 + i % 2, 9.5, 10 + (i % 3) * 0.1, 100.0) for i in range(60)]
        dates = [date(2026, 10, 1) + timedelta(days=i) for i in range(60)]
        h = feed.PriceHistory(candles=cs, last_bar_date=dates[-1], dates=dates)
        universe = [feed.Instrument("NVDA", "NVDA", "NVIDIA", 1.0, "Information Technology", "Semiconductors")]
        s = feed.build_market(feed.US_STOCK, universe, {"NVDA": h}).suggestions[0]
        self.assertEqual("NVDA", s["ticker"])
        self.assertEqual((cs[-1].open, cs[-1].high, cs[-1].low), (s["barOpen"], s["barHigh"], s["barLow"]))


if __name__ == "__main__":
    unittest.main()
