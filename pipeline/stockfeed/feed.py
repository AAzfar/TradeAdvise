"""Turns downloaded market data into feed JSON. Pure Python (no network, no pandas) so it is unit-tested.

Each suggestion matches the app's DailySuggestionDto (WatchlistRemote.kt) field for field; extra
fields (score, code) are ignored by the app's JSON parser.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from datetime import date, datetime, timedelta, timezone
from typing import Optional

from . import setup_analyzer as sa
from . import shariah
from . import valuation

SCHEMA_VERSION = 1
TOP_N = 200
DATA_SOURCE = "Yahoo (daily batch)"
MY_STOCK = "MY_STOCK"
US_STOCK = "US_STOCK"
DIVIDEND_LOOKBACK_DAYS = 365
MIN_LOADED_FRACTION = 0.5


@dataclass
class Instrument:
    """One candidate before analysis. `rank_value` orders the universe (market cap or traded value)."""

    ticker: str  # Yahoo ticker, e.g. 1155.KL or BRK-B
    symbol: str  # Display symbol, e.g. MAYBANK or BRK.B
    name: str
    rank_value: float = 0.0
    sector: Optional[str] = None
    industry: Optional[str] = None
    alt_names: list[str] = field(default_factory=list)


@dataclass
class PriceHistory:
    """Closed daily bars (oldest first) with the date of the last bar, plus cash dividends by ex-date."""

    candles: list[sa.Candle]
    last_bar_date: date
    dividends: list[tuple[date, float]] = field(default_factory=list)
    # Date of each candle, same order, when known (needed to check outcomes after a pick date).
    dates: list[date] = field(default_factory=list)

    @property
    def avg_traded_value(self) -> float:
        tail = self.candles[-50:]
        return sum(c.close * c.volume for c in tail) / len(tail) if tail else 0.0


@dataclass
class MarketResult:
    asset_class: str
    suggestions: list[dict]
    as_of: Optional[str]
    universe: int
    excluded_non_shariah: int
    failed: int
    shariah_list_as_of: Optional[str] = None


class MarketError(Exception):
    pass


def build_market(
    asset_class: str,
    universe: list[Instrument],
    histories: dict[str, PriceHistory],
    sc_list: Optional[shariah.ScList] = None,
    top_n: int = TOP_N,
) -> MarketResult:
    """Top `top_n` of the universe, minus non-Shariah counters, each analysed into a suggestion."""
    ranked = sorted(universe, key=lambda i: i.rank_value, reverse=True)[:top_n]
    if not ranked:
        raise MarketError("empty universe")

    suggestions, excluded, failed = [], 0, 0
    for inst in ranked:
        if asset_class == MY_STOCK:
            status, basis = shariah.classify_bursa(inst.ticker, [inst.name, inst.symbol, *inst.alt_names], sc_list or shariah.ScList())
        else:
            status, basis = shariah.classify_us(inst.sector, inst.industry)
        if status == shariah.NON_SHARIAH:
            excluded += 1
            continue

        history = histories.get(inst.ticker)
        if history is None or len(history.candles) < sa.MIN_CANDLES:
            failed += 1
            continue
        try:
            suggestions.append(_suggestion(asset_class, inst, history, status, basis))
        except ValueError:
            failed += 1

    attempted = len(ranked) - excluded
    if attempted and (attempted - failed) < attempted * MIN_LOADED_FRACTION:
        raise MarketError(f"only {attempted - failed} of {attempted} stocks had usable price history")

    suggestions.sort(key=lambda s: (-s["score"], -s["_traded_value"]))
    for s in suggestions:
        s.pop("_traded_value")
    as_of = max((s["generatedDate"] for s in suggestions), default=None)
    return MarketResult(
        asset_class=asset_class,
        suggestions=suggestions,
        as_of=as_of,
        universe=len(ranked),
        excluded_non_shariah=excluded,
        failed=failed,
        shariah_list_as_of=(sc_list.as_of if sc_list and sc_list.loaded else None) if asset_class == MY_STOCK else None,
    )


def _suggestion(asset_class: str, inst: Instrument, history: PriceHistory, status: str, basis: str) -> dict:
    candles = history.candles
    last_price = candles[-1].close
    analysis = sa.analyze(candles, last_price)

    cutoff = history.last_bar_date - timedelta(days=DIVIDEND_LOOKBACK_DAYS)
    trailing = sum(amount for d, amount in history.dividends if d > cutoff and amount > 0)
    pays = trailing > 0
    prefix = "MY" if asset_class == MY_STOCK else "US"
    code = shariah.bursa_code(inst.ticker) if asset_class == MY_STOCK else None

    return {
        "id": f"{prefix}-{code or inst.symbol}",
        "symbol": inst.symbol,
        "name": f"{inst.name} ({code})" if code else inst.name,
        "assetClass": asset_class,
        "shariahStatus": status,
        "shariahBasis": basis,
        "paysDividend": pays,
        "dividendYieldPercent": round(trailing / last_price * 100.0, 2) if pays else None,
        # Upcoming ex-dates and AGMs need per-company announcements, which a daily batch does not
        # have: null shows as "no data" in the app rather than "none".
        "exDividendDate": None,
        "hasAgm": None,
        "agmDate": None,
        "agmStatus": None,
        "setupType": analysis.setup_type,
        "timeframe": analysis.timeframe,
        "referencePrice": _r(analysis.last_price),
        "keySupport": _r(analysis.key_support),
        "keyResistance": _r(analysis.key_resistance),
        "catalystNote": f"{analysis.catalyst_note} Setup score {analysis.score}/3.",
        "riskWarning": analysis.risk_warning,
        "generatedDate": history.last_bar_date.isoformat(),
        "dataSource": DATA_SOURCE,
        "malaysiaVenue": None,
        # Metrics behind the setup, used by the app's checklist auto-checks.
        "atr": _r(analysis.atr),
        "sma20": _r(analysis.sma20),
        "sma50": _r(analysis.sma50) if analysis.sma50 is not None else None,
        "avgDailyValue": round(analysis.avg_daily_value, 2),
        "volumeRatio": round(analysis.volume_ratio, 3) if analysis.volume_ratio is not None else None,
        "adx": round(analysis.adx, 1) if analysis.adx is not None else None,
        "bollingerSqueeze": analysis.bollinger_squeeze,
        "score": analysis.score,
        "code": code,
        # Yahoo ticker, used by the ranking history to look the stock up again.
        "ticker": inst.ticker,
        # Last closed bar (dated generatedDate): the app records trade outcomes from its high and low.
        "barOpen": _r(candles[-1].open),
        "barHigh": _r(candles[-1].high),
        "barLow": _r(candles[-1].low),
        # Filled in by apply_valuations when fundamentals are available.
        "valuationTag": None,
        "valuationNote": None,
        "_traded_value": history.avg_traded_value,
    }


def apply_valuations(result: MarketResult, fundamentals: dict[str, valuation.Fundamentals]) -> int:
    """Tags the market's suggestions in place and returns how many were tagged."""
    values = valuation.value_market(fundamentals)
    tagged = 0
    for s in result.suggestions:
        v = values.get(s["ticker"])
        if v:
            s["valuationTag"], s["valuationNote"] = v.tag, v.note
            tagged += 1
    return tagged


def _r(v: float) -> float:
    return round(v, 4)


def assemble(
    results: list[MarketResult],
    errors: dict[str, str],
    now: Optional[datetime] = None,
    crypto_valuation: Optional[dict[str, dict]] = None,
) -> dict:
    """The feed document. A market in `errors` is listed with its error and no suggestions, so the
    app keeps that market's cached rows."""
    now = now or datetime.now(timezone.utc)
    markets = {}
    for r in results:
        markets[r.asset_class] = {
            "asOf": r.as_of,
            "count": len(r.suggestions),
            "universe": r.universe,
            "excludedNonShariah": r.excluded_non_shariah,
            "failed": r.failed,
            "shariahListAsOf": r.shariah_list_as_of,
            "error": None,
        }
    for market, message in errors.items():
        markets[market] = {"asOf": None, "count": 0, "error": message}
    return {
        "schemaVersion": SCHEMA_VERSION,
        "generatedAt": now.replace(microsecond=0).isoformat().replace("+00:00", "Z"),
        "markets": markets,
        "suggestions": [s for r in results for s in r.suggestions],
        # Coins are priced and tagged on the phone; null when every source failed.
        "cryptoValuation": {"asOf": now.date().isoformat(), "coins": crypto_valuation} if crypto_valuation else None,
    }
