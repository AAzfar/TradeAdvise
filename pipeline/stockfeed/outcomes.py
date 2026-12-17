"""Did the ranked picks work? Simulates each pick forward and summarises the results by rank.

Each pick is bought at its reference price (the close of its pick date), with the app's stop
(support − ranking.STOP_BUFFER_ATR × ATR) and a target at resistance; a volume breakout uses its own
plan (stop 1 × ATR under the broken level, 3R target, 20 trading days). Daily bars after the pick
date decide it, using the same rules as the app's OutcomeTracker:
- a bar that opens beyond a level exits at the open (gaps);
- a bar that touches both levels counts as stopped out (daily bars can't tell which came first);
- no level within the pick's horizon (HORIZON bars unless set): exit at that bar's close ("timeout");
- fewer bars than that so far and no level hit: "pending", left out of the results.
Results are in R: (exit − entry) / (entry − stop).
"""
from __future__ import annotations

from dataclasses import dataclass
from datetime import date
from statistics import mean
from typing import Iterable, Optional, Sequence

from . import setup_analyzer as sa

HORIZON = 10  # trading days
MAX_HORIZON = max(HORIZON, sa.VOLUME_BREAKOUT_HOLD_DAYS)

TARGET, STOP, TIMEOUT, PENDING = "target", "stop", "timeout", "pending"


@dataclass(frozen=True)
class Pick:
    as_of: date
    market: str
    symbol: str
    ticker: str
    rank: int
    actionable: bool
    score: int
    entry: float
    stop: float
    target: float
    horizon: int = HORIZON
    setup: str = ""


@dataclass(frozen=True)
class Outcome:
    result: str
    r: Optional[float]  # None while pending
    bars: int
    exit_date: Optional[date] = None  # None while pending


def simulate(pick: Pick, dates: Sequence[date], candles: Sequence[sa.Candle], horizon: Optional[int] = None) -> Optional[Outcome]:
    """None when the pick can't be tested (no risk: entry at or under the stop). `horizon` defaults to the pick's."""
    horizon = horizon or pick.horizon
    risk = pick.entry - pick.stop
    if risk <= 0.0:
        return None
    window = [(d, c) for d, c in zip(dates, candles) if d > pick.as_of][:horizon]
    after = [c for _, c in window]

    def r(exit_price: float) -> float:
        return (exit_price - pick.entry) / risk

    for i, c in enumerate(after, start=1):
        if c.open <= pick.stop:
            return Outcome(STOP, r(c.open), i, window[i - 1][0])
        if c.open >= pick.target:
            return Outcome(TARGET, r(c.open), i, window[i - 1][0])
        if c.low <= pick.stop:
            return Outcome(STOP, r(pick.stop), i, window[i - 1][0])
        if c.high >= pick.target:
            return Outcome(TARGET, r(pick.target), i, window[i - 1][0])
    if len(after) < horizon:
        return Outcome(PENDING, None, len(after))
    return Outcome(TIMEOUT, r(after[-1].close), len(after), window[-1][0])


@dataclass(frozen=True)
class GroupStats:
    label: str
    n: int
    target_pct: float
    stop_pct: float
    timeout_pct: float
    avg_r: float
    total_r: float


def group_stats(label: str, outcomes: Iterable[Outcome]) -> Optional[GroupStats]:
    done = [o for o in outcomes if o.result != PENDING and o.r is not None]
    if not done:
        return None
    n = len(done)

    def pct(result: str) -> float:
        return sum(o.result == result for o in done) * 100.0 / n

    return GroupStats(label, n, pct(TARGET), pct(STOP), pct(TIMEOUT), mean(o.r for o in done), sum(o.r for o in done))


RANK_BUCKETS = [(1, 10), (11, 25), (26, 50), (51, 100), (101, 10_000)]


def summarise(results: list[tuple[Pick, Outcome]]) -> list[GroupStats]:
    """Rows of the report: everything, buy setups vs the rest, rank buckets, markets."""
    groups: list[tuple[str, list[Outcome]]] = [
        ("All picks", [o for _, o in results]),
        ("Buy setups", [o for p, o in results if p.actionable]),
        ("Not buy setups", [o for p, o in results if not p.actionable]),
    ]
    for lo, hi in RANK_BUCKETS:
        label = f"Rank {lo}+" if hi >= 10_000 else f"Rank {lo}-{hi}"
        groups.append((label, [o for p, o in results if lo <= p.rank <= hi]))
    groups.append(("Rank 1-10, buy setups only", [o for p, o in results if p.rank <= 10 and p.actionable]))
    groups.append(("Volume breakouts", [o for p, o in results if p.actionable and p.setup == sa.SETUP_VOLUME_BREAKOUT]))
    for market, name in [("MY_STOCK", "Bursa"), ("US_STOCK", "US")]:
        groups.append((name, [o for p, o in results if p.market == market]))
        groups.append((f"{name} buy setups", [o for p, o in results if p.market == market and p.actionable]))
    return [g for g in (group_stats(label, os) for label, os in groups) if g]


def one_position_per_stock(results: list[tuple[Pick, Outcome]]) -> list[tuple[Pick, Outcome]]:
    """Keeps a pick only if the same stock has no simulated trade still open: you wouldn't buy a
    stock you already hold, and repeats of one stock would otherwise count many times."""
    open_until: dict[str, date] = {}
    kept = []
    for p, o in sorted(results, key=lambda po: (po[0].as_of, po[0].rank)):
        busy = open_until.get(p.ticker)
        if busy is not None and p.as_of <= busy:
            continue
        if o.exit_date is not None:
            open_until[p.ticker] = o.exit_date
        kept.append((p, o))
    return kept


def track_record(results: list[tuple[Pick, Outcome]]) -> dict:
    """Buy-setup results, one position per stock at a time, overall and by market."""
    buys = one_position_per_stock([(p, o) for p, o in results if p.actionable])

    def stats(rows):
        g = group_stats("", (o for _, o in rows))
        if g is None:
            return None
        wins = sum(1 for _, o in rows if o.r is not None and o.r > 0)
        return {
            "trades": g.n,
            "avgR": round(g.avg_r, 3),
            "totalR": round(g.total_r, 1),
            "winRatePercent": round(wins * 100.0 / g.n, 1),
            "targetHitPercent": round(g.target_pct, 1),
            "stoppedPercent": round(g.stop_pct, 1),
        }

    return {
        "buySetups": stats(buys),
        "byMarket": {m: s for m in ("MY_STOCK", "US_STOCK") if (s := stats([po for po in buys if po[0].market == m]))},
        "volumeBreakouts": stats([po for po in buys if po[0].setup == sa.SETUP_VOLUME_BREAKOUT]),
        "from": min((p.as_of for p, _ in buys), default=None),
        "to": max((p.as_of for p, _ in buys), default=None),
    }


def verdict(rows: list[GroupStats]) -> str:
    """One plain sentence comparing buy setups with the rest, and the top 10 with the rest."""
    by = {g.label: g for g in rows}
    parts = []
    buys, rest = by.get("Buy setups"), by.get("Not buy setups")
    if buys and rest:
        better = "better" if buys.avg_r > rest.avg_r else "worse"
        parts.append(
            f"Buy setups averaged {buys.avg_r:+.2f}R per trade over {buys.n} picks, {better} than the rest ({rest.avg_r:+.2f}R over {rest.n})."
        )
    top, everyone = by.get("Rank 1-10"), by.get("All picks")
    if top and everyone:
        better = "beat" if top.avg_r > everyone.avg_r else "trailed"
        parts.append(f"The top 10 averaged {top.avg_r:+.2f}R and {better} the average pick ({everyone.avg_r:+.2f}R).")
    if buys and buys.n < 30:
        parts.append("Fewer than 30 buy setups have finished, so treat this as early.")
    return " ".join(parts) or "No pick has finished yet."


def render_markdown(title: str, rows: list[GroupStats], notes: list[str], pending: int) -> str:
    lines = [f"# {title}", "", verdict(rows), ""]
    if rows:
        lines += [
            "| Group | Picks | Target hit | Stopped | Timed out | Avg R | Total R |",
            "|---|---:|---:|---:|---:|---:|---:|",
        ]
        for g in rows:
            lines.append(
                f"| {g.label} | {g.n} | {g.target_pct:.0f}% | {g.stop_pct:.0f}% | {g.timeout_pct:.0f}% | {g.avg_r:+.2f} | {g.total_r:+.1f} |"
            )
        lines.append("")
    lines.append(f"{pending} picks are still within their holding window ({HORIZON} trading days, "
                 f"{sa.VOLUME_BREAKOUT_HOLD_DAYS} for volume breakouts) and are not counted yet.")
    lines += ["", *[f"- {n}" for n in notes]]
    return "\n".join(lines) + "\n"
