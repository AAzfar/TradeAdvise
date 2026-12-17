"""Offline tests: python -m unittest discover -s tests (from pipeline/). No network, no yfinance."""
from __future__ import annotations

import json
import math
import sys
import tempfile
import unittest
from datetime import date, datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from stockfeed import feed, shariah  # noqa: E402
from stockfeed import setup_analyzer as sa  # noqa: E402


def candles(closes, rng=1.0, volume=lambda i: 100.0):
    out = []
    for i, c in enumerate(closes):
        o = c if i == 0 else closes[i - 1]
        out.append(sa.Candle(o, max(o, c) + rng, min(o, c) - rng, c, volume(i)))
    return out


class SetupAnalyzerParity(unittest.TestCase):
    """Same cases as the app's SetupAnalyzerTest.kt, so the two implementations stay in step."""

    def test_breakout_uses_broken_level_as_support(self):
        closes = [100.0 if i % 2 == 0 else 105.0 for i in range(40)] + [110.0]
        a = sa.analyze(candles(closes), 110.5)
        self.assertEqual(sa.SETUP_BREAKOUT, a.setup_type)
        self.assertTrue(105.0 <= a.key_support <= 110.5)
        self.assertGreater(a.key_resistance, 110.5)

    def test_projects_resistance_at_highs(self):
        a = sa.analyze(candles([100.0 + i for i in range(60)]), 170.0)
        self.assertTrue(a.resistance_projected)
        self.assertAlmostEqual(170.0 + sa.PROJECTED_RESISTANCE_ATR * a.atr, a.key_resistance)
        self.assertIn("projected", a.risk_warning)

    def test_levels_bracket_price(self):
        closes = [100.0 + 10 * math.sin(i / 5.0) for i in range(80)]
        a = sa.analyze(candles(closes), closes[-1])
        self.assertLess(a.key_support, closes[-1])
        self.assertGreater(a.key_resistance, closes[-1])

    def test_atr_is_mean_true_range(self):
        self.assertAlmostEqual(2.0, sa.atr(candles([100.0] * 30), 14))

    def test_volume_ratio_and_score(self):
        closes = [100.0 if i % 2 == 0 else 102.0 for i in range(40)]
        a = sa.analyze(candles(closes, volume=lambda i: 300.0 if i == 39 else 100.0), 102.0)
        self.assertAlmostEqual(3.0, a.volume_ratio)
        self.assertIn("3.0×", a.catalyst_note)
        self.assertGreaterEqual(a.score, 1)  # volume surge counts

    def test_rejects_too_few_candles(self):
        with self.assertRaises(ValueError):
            sa.analyze(candles([100.0] * 10), 100.0)


def breakout(closes, surge=True):
    """`closes`, then a close 3 above the last 20 days' high (4 above their closes), on 3× volume if `surge`."""
    closes = closes + [max(closes[-20:]) + 4.0]
    n = len(closes)
    return sa.analyze(candles(closes, volume=lambda i: 300.0 if surge and i == n - 1 else 100.0), closes[-1])


def choppy(n):
    return [100.0 + 3 * math.sin(i * 1.7) + 2 * math.sin(i * 0.9) for i in range(n)]


class VolumeBreakout(unittest.TestCase):
    """Same cases as VolumeBreakoutTest in the app's SetupAnalyzerTest.kt."""

    def test_adx_matches_the_app(self):
        closes = [100.0 + 10 * math.sin(i / 5.0) for i in range(80)]
        self.assertAlmostEqual(30.780755622716487, sa.adx(candles(closes)), places=9)
        self.assertIsNone(sa.adx(candles(closes[:27])))

    def test_squeeze_breakout_with_a_weak_trend(self):
        a = breakout(choppy(120) + [100.0 + 0.3 * math.sin(i * 1.7) for i in range(120, 149)])
        self.assertEqual(sa.SETUP_VOLUME_BREAKOUT, a.setup_type)
        self.assertTrue(a.bollinger_squeeze)
        self.assertLess(a.adx, sa.ADX_TRENDING)
        self.assertIn("Bollinger squeeze", a.catalyst_note)

    def test_trending_breakout_without_a_squeeze(self):
        a = breakout([100.0 + i for i in range(130)] + [229.0 + 3 * (i - 129) for i in range(130, 149)])
        self.assertEqual(sa.SETUP_VOLUME_BREAKOUT, a.setup_type)
        self.assertFalse(a.bollinger_squeeze)
        self.assertGreater(a.adx, sa.ADX_TRENDING)
        # Support is the broken level (the 20-day high); the target is 3R from a stop 1 ATR under it.
        self.assertAlmostEqual(287.0, a.key_support)
        self.assertAlmostEqual(290.0 + 3 * (290.0 - (287.0 - a.atr)), a.key_resistance)
        self.assertFalse(a.resistance_projected)
        self.assertIn("sell at the close after 20 trading days", a.risk_warning)

    def test_plain_breakout_without_trend_squeeze_or_volume(self):
        wide = choppy(130) + [100.0 + 6 * math.sin(i * 1.7) for i in range(130, 149)]
        a = breakout(wide)
        self.assertEqual(sa.SETUP_BREAKOUT, a.setup_type)  # choppy and widening: neither trend nor squeeze
        self.assertFalse(a.bollinger_squeeze)
        trend = [100.0 + i for i in range(149)]
        self.assertEqual(sa.SETUP_BREAKOUT, breakout(trend, surge=False).setup_type)  # no volume
        self.assertEqual(sa.SETUP_BREAKOUT, breakout(trend[-100:]).setup_type)  # under 140 days of history


class ShariahScreens(unittest.TestCase):
    def test_us_excludes_banks_insurers_alcohol(self):
        self.assertEqual(shariah.NON_SHARIAH, shariah.classify_us("Financials", "Diversified Banks")[0])
        self.assertEqual(shariah.NON_SHARIAH, shariah.classify_us("Financials", "Property & Casualty Insurance")[0])
        self.assertEqual(shariah.NON_SHARIAH, shariah.classify_us("Consumer Staples", "Distillers & Vintners")[0])
        self.assertEqual(shariah.NON_SHARIAH, shariah.classify_us("Consumer Discretionary", "Casinos & Gaming")[0])
        self.assertEqual((shariah.UNVERIFIED, shariah.RATIOS_PENDING), shariah.classify_us("Information Technology", "Semiconductors"))

    def test_bursa_fallback_without_sc_list(self):
        empty = shariah.ScList()
        self.assertEqual(shariah.NON_SHARIAH, shariah.classify_bursa("1155.KL", ["Malayan Banking Berhad"], empty)[0])
        self.assertEqual(shariah.NON_SHARIAH, shariah.classify_bursa("9999.KL", ["Some Bank Berhad"], empty)[0])
        self.assertEqual(shariah.UNVERIFIED, shariah.classify_bursa("5258.KL", ["Bank Islam Malaysia Berhad"], empty)[0])
        self.assertEqual(shariah.UNVERIFIED, shariah.classify_bursa("5347.KL", ["Tenaga Nasional Berhad"], empty)[0])

    def test_bursa_sc_list_is_authoritative(self):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "sc.csv"
            path.write_text("# as_of: 2026-11\ncode,name\n5347,\n,AEON CO. (M) BERHAD\n", encoding="utf-8")
            sc = shariah.load_sc_list(path)
        self.assertTrue(sc.loaded)
        self.assertEqual("2026-11", sc.as_of)
        self.assertEqual(shariah.COMPLIANT, shariah.classify_bursa("5347.KL", ["Tenaga Nasional Bhd"], sc)[0])
        self.assertEqual(shariah.COMPLIANT, shariah.classify_bursa("6599.KL", ["AEON Co. (M) Bhd"], sc)[0])
        status, basis = shariah.classify_bursa("7052.KL", ["Padini Holdings Berhad"], sc)
        self.assertEqual(shariah.NON_SHARIAH, status)
        self.assertIn("2026-11", basis)

    def test_bundled_sc_list(self):
        sc = shariah.load_sc_list(Path(__file__).resolve().parents[1] / "data" / "bursa_shariah.csv")
        self.assertTrue(sc.loaded)
        self.assertRegex(sc.as_of or "", r"^\d{4}-\d{2}-\d{2}$")
        self.assertGreater(len(sc.codes), 500)
        self.assertIn("5347", sc.codes)  # Tenaga
        self.assertNotIn("1155", sc.codes)  # Maybank: conventional bank
        self.assertNotIn("5106", sc.codes)  # Axis REIT is not in the share list...

        data = Path(__file__).resolve().parents[1] / "data"
        merged = shariah.load_sc_lists(data / "bursa_shariah.csv", data / "bursa_shariah_extra.csv")
        self.assertIn("5106", merged.codes)  # ...but is an Islamic REIT, kept via the extras file
        self.assertEqual(shariah.COMPLIANT, shariah.classify_bursa("5269.KL", ["Al-Salam Real Estate Investment Trust"], merged)[0])
        self.assertEqual(shariah.NON_SHARIAH, shariah.classify_bursa("5280.KL", ["KIP Real Estate Investment Trust"], merged)[0])

    def test_normalize_name(self):
        self.assertEqual(shariah.normalize_name("AEON Co. (M) Bhd"), shariah.normalize_name("AEON CO. (M) BERHAD"))
        self.assertEqual("IHH HEALTHCARE", shariah.normalize_name("IHH Healthcare Berhad"))


class FeedBuilder(unittest.TestCase):
    def history(self, n=60, close=10.0, dividends=()):
        return feed.PriceHistory(
            candles=candles([close + (i % 3) * 0.1 for i in range(n)]),
            last_bar_date=date(2026, 12, 14),
            dividends=list(dividends),
        )

    def test_removes_non_shariah_and_maps_fields(self):
        universe = [
            feed.Instrument("NVDA", "NVDA", "NVIDIA", 3.0, "Information Technology", "Semiconductors"),
            feed.Instrument("JPM", "JPM", "JPMorgan Chase", 2.0, "Financials", "Diversified Banks"),
            feed.Instrument("BRK-B", "BRK.B", "Berkshire Hathaway", 1.0, "Financials", "Multi-Sector Holdings"),
        ]
        histories = {
            "NVDA": self.history(dividends=[(date(2026, 9, 1), 0.04), (date(2025, 1, 1), 9.0)]),
            "JPM": self.history(),
            "BRK-B": self.history(),
        }
        r = feed.build_market(feed.US_STOCK, universe, histories)
        self.assertEqual(["NVDA", "BRK.B"], sorted([s["symbol"] for s in r.suggestions], key=["NVDA", "BRK.B"].index))
        self.assertEqual(1, r.excluded_non_shariah)
        nvda = next(s for s in r.suggestions if s["symbol"] == "NVDA")
        self.assertEqual("US-NVDA", nvda["id"])
        self.assertTrue(nvda["paysDividend"])  # only the dividend inside 365 days counts
        self.assertAlmostEqual(0.04 / nvda["referencePrice"] * 100, nvda["dividendYieldPercent"], places=2)
        self.assertIsNone(nvda["hasAgm"])
        self.assertEqual("2026-12-14", nvda["generatedDate"])
        self.assertNotIn("_traded_value", nvda)

    def test_top_n_applies_before_shariah_filter(self):
        universe = [feed.Instrument(f"T{i}", f"T{i}", f"Co {i}", float(100 - i), "Industrials", "Machinery") for i in range(5)]
        universe[0].industry = "Regional Banks"
        r = feed.build_market(feed.US_STOCK, universe, {i.ticker: self.history() for i in universe}, top_n=3)
        self.assertEqual(3, r.universe)
        self.assertEqual(2, len(r.suggestions))

    def test_bursa_ids_names_and_codes(self):
        universe = [feed.Instrument("5347.KL", "TENAGA", "Tenaga Nasional Berhad", 1.0)]
        r = feed.build_market(feed.MY_STOCK, universe, {"5347.KL": self.history()})
        s = r.suggestions[0]
        self.assertEqual(("MY-5347", "TENAGA", "Tenaga Nasional Berhad (5347)", "MY_STOCK"), (s["id"], s["symbol"], s["name"], s["assetClass"]))

    def test_fails_when_most_histories_missing(self):
        universe = [feed.Instrument(f"T{i}", f"T{i}", f"Co {i}", 1.0, "Industrials", "Machinery") for i in range(4)]
        with self.assertRaises(feed.MarketError):
            feed.build_market(feed.US_STOCK, universe, {"T0": self.history()})

    def test_assemble_keeps_failed_market_visible(self):
        r = feed.build_market(feed.MY_STOCK, [feed.Instrument("5347.KL", "TENAGA", "Tenaga", 1.0)], {"5347.KL": self.history()})
        doc = feed.assemble([r], {feed.US_STOCK: "RuntimeError: boom"}, datetime(2026, 12, 15, 9, 30, tzinfo=timezone.utc))
        self.assertEqual("2026-12-15T09:30:00Z", doc["generatedAt"])
        self.assertEqual("RuntimeError: boom", doc["markets"]["US_STOCK"]["error"])
        self.assertIsNone(doc["markets"]["MY_STOCK"]["error"])
        json.dumps(doc)  # serialisable


class OpenBar(unittest.TestCase):
    def test_drops_todays_bar_before_close(self):
        import build_feed

        h = feed.PriceHistory(candles=candles([10.0] * 40), last_bar_date=date(2026, 12, 15))
        during = datetime(2026, 12, 15, 5, 0, tzinfo=timezone.utc)  # 13:00 MYT
        after = datetime(2026, 12, 15, 10, 0, tzinfo=timezone.utc)  # 18:00 MYT
        self.assertEqual(39, len(build_feed.drop_open_bar(h, feed.MY_STOCK, during).candles))
        self.assertEqual(40, len(build_feed.drop_open_bar(h, feed.MY_STOCK, after).candles))


if __name__ == "__main__":
    unittest.main()
