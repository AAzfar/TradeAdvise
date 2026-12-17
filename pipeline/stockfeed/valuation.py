"""Tags stocks that look undervalued, or cheap for a reason. Pure Python, no network.

A stock is UNDERVALUED when at least MIN_SIGNALS measures say it is cheap AND every quality check
passes. One that is cheap but shrinking, burning cash or facing lower earnings is VALUE_TRAP_RISK.
Missing data never counts in a stock's favour: a check that can't be made blocks the tag.

Coins are tagged on the phone (CryptoValuation.kt), which has their prices; this module only
prepares the on-chain and supply numbers for it.
"""
from __future__ import annotations

from dataclasses import dataclass
from statistics import mean, median
from typing import Callable, Optional

UNDERVALUED = "UNDERVALUED"
VALUE_TRAP_RISK = "VALUE_TRAP_RISK"

MIN_SIGNALS = 2
MIN_PEERS = 5
PEER_DISCOUNT = 0.8  # "below peers" means at least 20% below their median
MAX_PEG = 1.0
# Growth outside this range is noise or a rebound from a bad year, so PEG is not used.
PEG_GROWTH_RANGE = (5.0, 40.0)
MAX_PB = 1.0
MIN_YIELD = 3.0
YIELD_PREMIUM = 1.2  # yield at least 20% above its own 5-year average
MAX_PAYOUT = 0.8
MIN_ROE = 0.12
MAX_DEBT_TO_EQUITY = 100.0  # percent
MAX_EARNINGS_DROP = 0.10
MAX_REVENUE_DROP = 0.01  # within 1% is flat

FINANCIALS = "Financial Services"
ASSET_HEAVY = {FINANCIALS, "Real Estate", "Utilities", "Energy", "Basic Materials", "Industrials"}
# A low P/E here often means earnings are at a peak, so P/E, PEG and P/FCF count as one signal.
CYCLICAL_SECTORS = {"Energy", "Basic Materials"}
CYCLICAL_INDUSTRIES = {"Semiconductors", "Semiconductor Equipment & Materials", "Computer Hardware", "Farm Products"}


@dataclass
class Fundamentals:
    """Ratios as Yahoo reports them: ROE, growth and payout are fractions; yields and debt are percent."""

    sector: Optional[str] = None
    industry: Optional[str] = None
    trailing_pe: Optional[float] = None
    forward_pe: Optional[float] = None
    price_to_book: Optional[float] = None
    market_cap: Optional[float] = None
    free_cash_flow: Optional[float] = None
    return_on_equity: Optional[float] = None
    debt_to_equity: Optional[float] = None
    revenue_growth: Optional[float] = None
    dividend_yield: Optional[float] = None
    five_year_yield: Optional[float] = None
    payout_ratio: Optional[float] = None

    @property
    def price_to_fcf(self) -> Optional[float]:
        if not self.market_cap or not self.free_cash_flow or self.free_cash_flow <= 0:
            return None
        return self.market_cap / self.free_cash_flow

    @property
    def is_cyclical(self) -> bool:
        return self.sector in CYCLICAL_SECTORS or self.industry in CYCLICAL_INDUSTRIES


@dataclass
class Valuation:
    tag: str
    note: str


def value_market(stocks: dict[str, Fundamentals]) -> dict[str, Valuation]:
    """Tags for one market. Peers are the other stocks given, so pass a whole market at once."""
    out = {}
    for ticker in stocks:
        v = _value(ticker, stocks)
        if v:
            out[ticker] = v
    return out


def _value(ticker: str, stocks: dict[str, Fundamentals]) -> Optional[Valuation]:
    f = stocks[ticker]
    earnings, other = _earnings_signals(ticker, stocks), _other_signals(f)
    count = (min(len(earnings), 1) if f.is_cyclical else len(earnings)) + len(other)
    if count < MIN_SIGNALS:
        return None
    cheap = "Cheap on " + ", ".join(earnings + other) + "."

    problems = _trap_signs(f)
    if problems:
        return Valuation(VALUE_TRAP_RISK, f"{cheap} But {' and '.join(problems)}.")
    if not _quality_ok(f):
        return None
    quality = [f"ROE {f.return_on_equity * 100:.0f}%", f"revenue {f.revenue_growth * 100:+.0f}%"]
    if f.debt_to_equity is not None:
        quality.append(f"debt/equity {f.debt_to_equity:.0f}%")
    return Valuation(UNDERVALUED, f"{cheap} Quality: {', '.join(quality)}.")


def _earnings_signals(ticker: str, stocks: dict[str, Fundamentals]) -> list[str]:
    f = stocks[ticker]
    out = []
    peer_pe = _peer_median(ticker, stocks, lambda s: s.trailing_pe)
    if _positive(f.trailing_pe) and peer_pe and f.trailing_pe <= PEER_DISCOUNT * peer_pe:
        out.append(f"P/E {f.trailing_pe:.1f} (peers {peer_pe:.1f})")
    if _positive(f.trailing_pe) and _positive(f.forward_pe):
        growth = (f.trailing_pe / f.forward_pe - 1.0) * 100.0
        if PEG_GROWTH_RANGE[0] <= growth <= PEG_GROWTH_RANGE[1] and f.trailing_pe / growth < MAX_PEG:
            out.append(f"PEG {f.trailing_pe / growth:.2f}")
    if f.sector != FINANCIALS:  # a lender's cash flow includes deposits and loans
        peer_fcf = _peer_median(ticker, stocks, lambda s: s.price_to_fcf)
        if f.price_to_fcf and peer_fcf and f.price_to_fcf <= PEER_DISCOUNT * peer_fcf:
            out.append(f"P/FCF {f.price_to_fcf:.1f} (peers {peer_fcf:.1f})")
    return out


def _other_signals(f: Fundamentals) -> list[str]:
    out = []
    if f.sector in ASSET_HEAVY and _positive(f.price_to_book) and f.price_to_book < MAX_PB:
        out.append(f"P/B {f.price_to_book:.2f}")
    if (
        _positive(f.dividend_yield)
        and _positive(f.five_year_yield)
        and f.dividend_yield >= max(MIN_YIELD, YIELD_PREMIUM * f.five_year_yield)
        and _positive(f.payout_ratio)
        and f.payout_ratio <= MAX_PAYOUT
    ):
        out.append(f"yield {f.dividend_yield:.1f}% (5-year average {f.five_year_yield:.1f}%)")
    return out


def _trap_signs(f: Fundamentals) -> list[str]:
    out = []
    if f.revenue_growth is not None and f.revenue_growth < -MAX_REVENUE_DROP:
        out.append(f"revenue is down {-f.revenue_growth * 100:.0f}%")
    if f.sector != FINANCIALS and f.free_cash_flow is not None and f.free_cash_flow < 0:
        out.append("free cash flow is negative")
    if _positive(f.trailing_pe) and _positive(f.forward_pe):
        change = f.trailing_pe / f.forward_pe - 1.0
        if change < -MAX_EARNINGS_DROP:
            out.append(f"earnings are forecast to fall {-change * 100:.0f}%")
    return out


def _quality_ok(f: Fundamentals) -> bool:
    """Every check needs data. Trap signs are tested first, so this covers what is left."""
    if f.return_on_equity is None or f.return_on_equity < MIN_ROE or f.revenue_growth is None:
        return False
    if not _positive(f.trailing_pe) or not _positive(f.forward_pe):
        return False
    if f.sector == FINANCIALS:  # borrowing is a lender's business, so its debt and cash flow aren't judged
        return True
    return _positive(f.free_cash_flow) and f.debt_to_equity is not None and f.debt_to_equity <= MAX_DEBT_TO_EQUITY


def _peer_median(
    ticker: str, stocks: dict[str, Fundamentals], value: Callable[[Fundamentals], Optional[float]]
) -> Optional[float]:
    """Median of the same industry, or of the sector when the industry has under MIN_PEERS peers."""
    me = stocks[ticker]
    for group in ("industry", "sector"):
        name = getattr(me, group)
        if not name:
            continue
        values = [value(s) for t, s in stocks.items() if t != ticker and getattr(s, group) == name]
        values = [v for v in values if _positive(v)]
        if len(values) >= MIN_PEERS:
            return median(values)
    return None


def _positive(v: Optional[float]) -> bool:
    return v is not None and v > 0


# Crypto

USAGE_RECENT_DAYS = 30
USAGE_MIN_PRIOR_DAYS = 90


def coin_metrics(
    market: Optional[dict], mvrv: Optional[float], addresses: list[float], fees: Optional[dict]
) -> dict:
    """One coin's numbers for the app. `market` is a CoinGecko row, `addresses` daily active addresses
    (oldest first) and `fees` a DefiLlama row, used when there is no address data."""
    cap = (market or {}).get("market_cap") or None
    fdv = (market or {}).get("fully_diluted_valuation") or None
    usage, basis = None, None
    if len(addresses) >= USAGE_RECENT_DAYS + USAGE_MIN_PRIOR_DAYS:
        prior = mean(addresses[:-USAGE_RECENT_DAYS])
        if prior > 0:
            usage, basis = mean(addresses[-USAGE_RECENT_DAYS:]) / prior, "active addresses"
    elif fees and fees.get("total30d") is not None and (fees.get("monthlyAverage1y") or 0) > 0:
        usage, basis = fees["total30d"] / fees["monthlyAverage1y"], "network fees"
    return {
        "mvrv": round(mvrv, 3) if mvrv is not None else None,
        "marketCap": cap,
        "circulatingShare": round(min(cap / fdv, 1.0), 3) if cap and fdv else None,
        "usageRatio": round(usage, 3) if usage is not None else None,
        "usageBasis": basis,
    }
