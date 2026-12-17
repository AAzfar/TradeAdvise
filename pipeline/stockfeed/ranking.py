"""The app's watchlist ranking, in Python, so the pipeline can record and test it.

A port of PickRanker (app/.../domain/trade/PickRanking.kt) and of the buy-setup rule in
TradeSignalEngine.suggest (app/.../domain/trade/TradeSignal.kt), including tick rounding. Change both
together; tests/test_ranking.py mirrors the app's PickRankerTest.

Works on feed suggestion dicts (the keys of daily_suggestions.json).
"""
from __future__ import annotations

import math
from dataclasses import dataclass
from decimal import ROUND_FLOOR, ROUND_HALF_UP, Decimal
from typing import Optional

from . import setup_analyzer as sa
from .outcomes import HORIZON

# 0.5 × ATR stop and a 1:1.5 minimum: chosen from the 250-day backtest (see README, "Does the ranking work?").
STOP_BUFFER_ATR = 0.5
MAX_STOP_DISTANCE_ATR = 3.0
MIN_RISK_REWARD = 1.5
NEAR_SUPPORT_ATR = 1.5
VOLUME_SURGE_RATIO = 1.5
RR_CAP = 4.0
BREAKOUT_PENALTY = 2.0  # breakouts did worst in the backtest, so they rank lower
BURSA_BUY_SETUP_PENALTY = 2.0  # Bursa buy setups lost money in the backtest; US ones didn't (volume breakouts exempt)


@dataclass(frozen=True)
class Rank:
    position: int
    score: int
    risk_reward: Optional[float]
    upside_percent: float
    actionable: bool
    target_projected: bool
    points: float
    stop: float  # support − stop_buffer_atr × ATR, unrounded: the level outcomes are tested against
    target: float  # resistance (for a volume breakout, the 3R target)
    volume_breakout: bool = False
    hold_days: int = 10  # trading days before the simulated trade exits at the close


def tick(price: float, asset_class: str) -> Decimal:
    if asset_class == "MY_STOCK":
        if price < 1.0:
            return Decimal("0.005")
        if price < 10.0:
            return Decimal("0.01")
        if price < 100.0:
            return Decimal("0.02")
        return Decimal("0.10")
    if asset_class == "US_STOCK":
        return Decimal("0.0001") if price < 1.0 else Decimal("0.01")
    # Crypto: five significant figures.
    return Decimal(10) ** (math.floor(math.log10(max(price, 1e-12))) - 4)


def _round(price: float, asset_class: str, mode: str) -> float:
    if price <= 0.0:
        return price
    t = tick(price, asset_class)
    return float((Decimal(repr(price)) / t).to_integral_value(rounding=mode) * t)


def round_down(price: float, asset_class: str) -> float:
    return _round(price, asset_class, ROUND_FLOOR)


def round_nearest(price: float, asset_class: str) -> float:
    return _round(price, asset_class, ROUND_HALF_UP)


def is_volume_breakout(s: dict) -> bool:
    return s.get("setupType") == sa.SETUP_VOLUME_BREAKOUT


def stop_buffer_atr(s: dict) -> float:
    """ATRs between the stop and key support: 1 under a volume breakout's broken level, else STOP_BUFFER_ATR."""
    return sa.VOLUME_BREAKOUT_STOP_ATR if is_volume_breakout(s) else STOP_BUFFER_ATR


def hold_days(s: dict) -> int:
    return sa.VOLUME_BREAKOUT_HOLD_DAYS if is_volume_breakout(s) else HORIZON


def is_buy_setup(s: dict) -> bool:
    """True when the app's trade signal would say "Buy setup" for this suggestion."""
    if s.get("shariahStatus") == "NON_SHARIAH":
        return False
    price, support, resistance, atr = s.get("referencePrice"), s.get("keySupport"), s.get("keyResistance"), s.get("atr")
    if price is None or support is None or resistance is None or not atr or atr <= 0.0:
        return False
    ac = s["assetClass"]
    stop = round_down(support - stop_buffer_atr(s) * atr, ac)
    if stop <= 0.0:
        return False
    entry = round_nearest(price, ac)
    target = round_down(resistance, ac)
    risk = entry - stop
    if risk <= 0.0 or s.get("setupType") == sa.SETUP_RANGE:
        return False
    if is_volume_breakout(s):
        # The tested rule: no trend filter or stop cap (ADX or a squeeze stands in), a fixed 3R target.
        return (target - entry) / risk + 1e-9 >= MIN_RISK_REWARD
    sma20, sma50 = s.get("sma20"), s.get("sma50")
    if sma20 is not None and sma50 is not None and not (price > sma50 and sma20 > sma50):
        return False
    if risk > MAX_STOP_DISTANCE_ATR * atr:
        return False
    return (target - entry) / risk + 1e-9 >= MIN_RISK_REWARD


def score(s: dict) -> int:
    price, atr, sma50, vol = s["referencePrice"], s.get("atr"), s.get("sma50"), s.get("volumeRatio")
    near = atr is not None and price - s["keySupport"] <= NEAR_SUPPORT_ATR * atr
    above = sma50 is not None and price > sma50
    surge = vol is not None and vol >= VOLUME_SURGE_RATIO
    return int(near) + int(above) + int(surge)


def rank(suggestions: list[dict]) -> dict[str, Rank]:
    """Rank of every suggestion by id, 1 = most attractive (same order as the app)."""
    rated = []
    for s in suggestions:
        entry = s["referencePrice"]
        stop = s["keySupport"] - stop_buffer_atr(s) * (s.get("atr") or 0.0)
        risk = entry - stop
        rr = (s["keyResistance"] - entry) / risk if risk > 0.0 else None
        upside = (s["keyResistance"] - entry) / entry * 100.0 if entry > 0.0 else 0.0
        sc = score(s)
        trigger = s.get("setupType") != sa.SETUP_RANGE
        projected = "resistance is projected" in (s.get("riskWarning") or "")
        points = (
            sc * 2.0
            + max(min(rr or 0.0, RR_CAP), 0.0)
            + (1.0 if trigger else 0.0)
            + (0.5 if s.get("shariahStatus") == "SHARIAH_COMPLIANT" else 0.0)
            - (0.5 if projected else 0.0)
            - (BREAKOUT_PENALTY if s.get("setupType") == sa.SETUP_BREAKOUT else 0.0)
        )
        buy = is_buy_setup(s)
        vb = buy and is_volume_breakout(s)
        # Volume breakouts made money in both markets out of sample, so the Bursa penalty skips them.
        if buy and not vb and s.get("assetClass") == "MY_STOCK":
            points -= BURSA_BUY_SETUP_PENALTY
        rated.append((s, sc, rr, upside, buy, projected, points, stop, vb))

    # Buy setups first, volume breakouts first among them, then by points.
    rated.sort(key=lambda r: (not r[4], not r[8], -r[6], -r[3], r[0]["symbol"]))
    return {
        s["id"]: Rank(i + 1, sc, rr, upside, actionable, projected, points, stop, s["keyResistance"], vb, hold_days(s))
        for i, (s, sc, rr, upside, actionable, projected, points, stop, vb) in enumerate(rated)
    }
