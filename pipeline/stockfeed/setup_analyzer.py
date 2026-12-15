"""Rule-based daily setup analysis.

A line-for-line port of the app's Kotlin SetupAnalyzer
(app/src/main/java/com/tradeadvise/app/domain/market/SetupAnalyzer.kt), so a stock card from the
feed and a crypto card computed on the phone use the same formulas. Change both together.

Adds one thing the app does not have: a 0-3 setup score (near support, above the 50-day average,
volume surge), used to order the feed.
"""
from __future__ import annotations

from dataclasses import dataclass
from statistics import mean
from typing import Optional, Sequence

MIN_CANDLES = 30
TIMEFRAME = "Daily"
ATR_PERIOD = 14
PIVOT_WING = 3
LEVEL_LOOKBACK = 90
BREAKOUT_LOOKBACK = 20
PROJECTED_RESISTANCE_ATR = 3.0
PROJECTED_SUPPORT_ATR = 2.0

SETUP_BREAKOUT = "Breakout Above Resistance"
SETUP_PULLBACK = "Pullback in Uptrend"
SETUP_SUPPORT_BOUNCE = "Support Bounce"
SETUP_RANGE = "Range: No Clear Trigger"

# Score inputs.
NEAR_SUPPORT_ATR = 1.5
VOLUME_SURGE_RATIO = 1.5


@dataclass(frozen=True)
class Candle:
    open: float
    high: float
    low: float
    close: float
    volume: float


@dataclass(frozen=True)
class SetupAnalysis:
    setup_type: str
    timeframe: str
    last_price: float
    key_support: float
    key_resistance: float
    resistance_projected: bool
    atr: float
    change_7d_percent: Optional[float]
    volume_ratio: Optional[float]
    above_sma50: Optional[bool]
    sma20: float
    sma50: Optional[float]
    avg_daily_value: float  # 20-day average of close x volume
    catalyst_note: str
    risk_warning: str
    score: int


def analyze(closed: Sequence[Candle], last_price: float) -> SetupAnalysis:
    """`closed`: fully closed daily candles, oldest first."""
    if len(closed) < MIN_CANDLES:
        raise ValueError(f"Need at least {MIN_CANDLES} closed candles, got {len(closed)}")
    if last_price <= 0.0:
        raise ValueError("last_price must be positive")

    a = atr(closed, ATR_PERIOD)
    sma20 = mean(c.close for c in closed[-20:])
    sma50 = mean(c.close for c in closed[-50:]) if len(closed) >= 50 else None
    window = list(closed[-LEVEL_LOOKBACK:])

    recent_low = min(c.low for c in closed[-20:])
    below = [p for p in pivot_lows(window) if p < last_price]
    if below:
        support = max(below)
    elif recent_low < last_price:
        support = recent_low
    else:
        support = last_price - PROJECTED_SUPPORT_ATR * a

    range_high = max(c.high for c in window)
    above = [p for p in pivot_highs(window) if p > last_price]
    pivot_resistance = min(above) if above else None
    resistance_projected = pivot_resistance is None and range_high <= last_price
    if pivot_resistance is not None:
        resistance = pivot_resistance
    elif range_high > last_price:
        resistance = range_high
    else:
        resistance = last_price + PROJECTED_RESISTANCE_ATR * a

    last_closed = closed[-1]
    prior_high = max(c.high for c in closed[:-1][-BREAKOUT_LOOKBACK:])
    ten_day_high = max(c.high for c in closed[-10:])
    if last_closed.close > prior_high and last_price > prior_high:
        setup_type, key_support = SETUP_BREAKOUT, min(max(support, prior_high), last_price)
    elif sma50 is not None and last_price > sma50 and abs(last_price - sma20) <= a and last_price < ten_day_high:
        setup_type, key_support = SETUP_PULLBACK, support
    elif last_price - support <= 1.5 * a and last_closed.close > last_closed.open:
        setup_type, key_support = SETUP_SUPPORT_BOUNCE, support
    else:
        setup_type, key_support = SETUP_RANGE, support

    change_7d = (last_price / closed[-7].close - 1.0) * 100.0 if len(closed) >= 7 else None
    prior_volumes = [c.volume for c in closed[:-1][-20:]]
    avg_volume = mean(prior_volumes) if prior_volumes else 0.0
    volume_ratio = last_closed.volume / avg_volume if avg_volume > 0.0 else None
    above_sma50 = (last_price > sma50) if sma50 is not None else None

    score = (
        int(last_price - key_support <= NEAR_SUPPORT_ATR * a)
        + int(bool(above_sma50))
        + int(volume_ratio is not None and volume_ratio >= VOLUME_SURGE_RATIO)
    )

    return SetupAnalysis(
        setup_type=setup_type,
        timeframe=TIMEFRAME,
        last_price=last_price,
        key_support=key_support,
        key_resistance=resistance,
        resistance_projected=resistance_projected,
        atr=a,
        change_7d_percent=change_7d,
        volume_ratio=volume_ratio,
        above_sma50=above_sma50,
        sma20=sma20,
        sma50=sma50,
        avg_daily_value=mean(c.close * c.volume for c in closed[-20:]),
        catalyst_note=_catalyst_note(change_7d, volume_ratio, above_sma50),
        risk_warning=_risk_warning(last_price, key_support, a, resistance_projected),
        score=score,
    )


def atr(candles: Sequence[Candle], period: int) -> float:
    trs = [
        max(cur.high - cur.low, abs(cur.high - prev.close), abs(cur.low - prev.close))
        for prev, cur in zip(candles, candles[1:])
    ]
    return mean(trs[-period:])


def pivot_lows(c: Sequence[Candle], wing: int = PIVOT_WING) -> list[float]:
    return [
        c[i].low
        for i in range(wing, len(c) - wing)
        if all(c[j].low >= c[i].low for j in range(i - wing, i + wing + 1))
    ]


def pivot_highs(c: Sequence[Candle], wing: int = PIVOT_WING) -> list[float]:
    return [
        c[i].high
        for i in range(wing, len(c) - wing)
        if all(c[j].high <= c[i].high for j in range(i - wing, i + wing + 1))
    ]


def _catalyst_note(change_7d, volume_ratio, above_sma50) -> str:
    parts = []
    if change_7d is not None:
        parts.append(f"7-day change {_signed(change_7d)}%")
    if volume_ratio is not None:
        parts.append(f"yesterday's volume {volume_ratio:.1f}× its 20-day average")
    if above_sma50 is not None:
        parts.append("price above the 50-day average" if above_sma50 else "price below the 50-day average")
    if not parts:
        return "Auto-generated from daily candles."
    text = ", ".join(parts)
    return text[0].upper() + text[1:] + "."


def _risk_warning(price, support, a, resistance_projected) -> str:
    atr_pct = a / price * 100.0
    text = f"Daily range (ATR {ATR_PERIOD}) is {atr_pct:.1f}% of price. Size from the full stop distance."
    if price - support > 2.5 * a:
        text += " Support is far below, so a stop there is wide."
    if resistance_projected:
        text += f" At range highs: resistance is projected ({int(PROJECTED_RESISTANCE_ATR)} × ATR), not tested."
    return text


def _signed(v: float) -> str:
    return ("+" if v >= 0 else "") + f"{v:.1f}"
