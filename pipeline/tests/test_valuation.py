"""Offline tests for the valuation tags: python -m unittest discover -s tests (from pipeline/)."""
from __future__ import annotations

import sys
import unittest
from dataclasses import replace
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from stockfeed import feed, fetch, valuation  # noqa: E402
from stockfeed.valuation import Fundamentals  # noqa: E402

PEER = Fundamentals(
    sector="Technology", industry="Software", trailing_pe=20.0, forward_pe=19.5, price_to_book=3.0,
    market_cap=2000.0, free_cash_flow=100.0, return_on_equity=0.15, debt_to_equity=40.0, revenue_growth=0.05,
)
# Cheap on P/E (10 against 20) and P/FCF (10 against 20), and healthy.
CHEAP = replace(PEER, trailing_pe=10.0, forward_pe=9.8, market_cap=1000.0)


def value(stock, peers=5, peer=PEER):
    peer = replace(peer, sector=stock.sector, industry=stock.industry)
    return valuation.value_market({"X": stock, **{f"P{i}": peer for i in range(peers)}}).get("X")


class StockValuation(unittest.TestCase):
    def test_cheap_and_healthy_is_undervalued(self):
        v = value(CHEAP)
        self.assertEqual(valuation.UNDERVALUED, v.tag)
        self.assertEqual("Cheap on P/E 10.0 (peers 20.0), P/FCF 10.0 (peers 20.0). Quality: ROE 15%, revenue +5%, debt/equity 40%.", v.note)

    def test_average_stock_and_single_signal_are_not_tagged(self):
        self.assertIsNone(value(PEER))
        self.assertIsNone(value(replace(CHEAP, market_cap=2000.0)))

    def test_trap_signs_replace_the_tag(self):
        for change, text in [
            ({"revenue_growth": -0.08}, "revenue is down 8%"),
            ({"forward_pe": 12.5}, "earnings are forecast to fall 20%"),
        ]:
            v = value(replace(CHEAP, **change))
            self.assertEqual(valuation.VALUE_TRAP_RISK, v.tag)
            self.assertIn(text, v.note)

    def test_negative_cash_flow_is_a_trap_sign(self):
        v = value(replace(CHEAP, free_cash_flow=-5.0, forward_pe=8.5))  # P/E and PEG
        self.assertEqual(valuation.VALUE_TRAP_RISK, v.tag)
        self.assertIn("free cash flow is negative", v.note)

    def test_weak_quality_or_missing_data_blocks_the_tag(self):
        for change in [
            {"return_on_equity": 0.08}, {"debt_to_equity": 150.0},
            {"return_on_equity": None}, {"debt_to_equity": None}, {"revenue_growth": None}, {"forward_pe": None},
        ]:
            self.assertIsNone(value(replace(CHEAP, **change)), change)

    def test_cyclicals_need_more_than_cheap_earnings(self):
        semi = replace(CHEAP, industry="Semiconductors")
        self.assertIsNone(value(semi))
        self.assertEqual(
            valuation.UNDERVALUED, value(replace(semi, dividend_yield=5.0, five_year_yield=3.0, payout_ratio=0.5)).tag
        )

    def test_peg_ignores_rebounds(self):
        self.assertIsNone(value(replace(CHEAP, market_cap=2000.0, forward_pe=3.0)))

    def test_high_yield_with_an_unsafe_payout_does_not_count(self):
        s = replace(CHEAP, market_cap=2000.0, dividend_yield=9.0, five_year_yield=4.0, payout_ratio=1.3)
        self.assertIsNone(value(s))

    def test_financials_are_not_judged_on_debt_or_cash_flow(self):
        bank = replace(CHEAP, sector=valuation.FINANCIALS, industry="Banks", price_to_book=0.8, debt_to_equity=None, free_cash_flow=-9.0)
        self.assertEqual(valuation.UNDERVALUED, value(bank).tag)

    def test_peers_fall_back_to_the_sector_then_give_up(self):
        stocks = {"X": replace(CHEAP, industry="Niche"), **{f"P{i}": PEER for i in range(5)}}
        self.assertIn("X", valuation.value_market(stocks))
        self.assertIsNone(value(CHEAP, peers=4))


class YahooFundamentals(unittest.TestCase):
    INFO = {"sector": "Energy", "currency": "MYR", "financialCurrency": "MYR", "trailingPE": 9, "forwardPE": float("nan"), "priceToBook": "Infinity"}

    def test_bad_numbers_become_missing(self):
        f = fetch._to_fundamentals(self.INFO)
        self.assertEqual((9.0, None, None, None), (f.trailing_pe, f.forward_pe, f.price_to_book, f.market_cap))

    def test_currency_mismatch_is_skipped(self):
        self.assertIsNone(fetch._to_fundamentals({**self.INFO, "financialCurrency": "SGD"}))


class CoinMetrics(unittest.TestCase):
    def test_addresses_are_preferred_over_fees(self):
        m = valuation.coin_metrics(
            {"market_cap": 70.0, "fully_diluted_valuation": 100.0}, 0.87654, [100.0] * 150 + [120.0] * 30,
            {"total30d": 1.0, "monthlyAverage1y": 2.0},
        )
        self.assertEqual(
            {"mvrv": 0.877, "marketCap": 70.0, "circulatingShare": 0.7, "usageRatio": 1.2, "usageBasis": "active addresses"}, m
        )

    def test_fees_are_used_without_address_history(self):
        m = valuation.coin_metrics(None, None, [], {"total30d": 3.0, "monthlyAverage1y": 2.0})
        self.assertEqual((1.5, "network fees", None, None), (m["usageRatio"], m["usageBasis"], m["mvrv"], m["circulatingShare"]))


class FeedDocument(unittest.TestCase):
    def test_tags_reach_the_rows_and_coins_the_document(self):
        rows = [{"ticker": "X", "valuationTag": None, "valuationNote": None}, {"ticker": "P0", "valuationTag": None, "valuationNote": None}]
        result = feed.MarketResult(feed.US_STOCK, rows, "2026-12-17", 2, 0, 0)
        self.assertEqual(1, feed.apply_valuations(result, {"X": CHEAP, **{f"P{i}": PEER for i in range(5)}}))
        self.assertEqual([valuation.UNDERVALUED, None], [r["valuationTag"] for r in rows])

        now = datetime(2026, 12, 17, tzinfo=timezone.utc)
        doc = feed.assemble([result], {}, now, {"BTC": {"mvrv": 0.9}})
        self.assertEqual({"asOf": "2026-12-17", "coins": {"BTC": {"mvrv": 0.9}}}, doc["cryptoValuation"])
        self.assertIsNone(feed.assemble([result], {}, now)["cryptoValuation"])


if __name__ == "__main__":
    unittest.main()
