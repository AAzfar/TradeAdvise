"""Network side of the pipeline: universes and batch price downloads.

Kept small and separate from feed.py so everything else runs without yfinance or pandas.
Request volume per run: 1 screener call for Bursa, 1 CSV download for the US list, and batch
history downloads in chunks of CHUNK tickers. No proxies, no retries beyond yfinance's own.
"""
from __future__ import annotations

import csv
import io
import logging
import math
import urllib.request
from datetime import date

from . import setup_analyzer as sa
from .feed import Instrument, PriceHistory

log = logging.getLogger(__name__)

# Open dataset (datahub.io "s-and-p-500-companies"): Symbol, Security, GICS Sector, GICS Sub-Industry.
SP500_CSV_URL = "https://raw.githubusercontent.com/datasets/s-and-p-500-companies/main/data/constituents.csv"
BURSA_SCREEN_SIZE = 250
HISTORY_PERIOD = "9mo"
CHUNK = 100


def us_universe() -> list[Instrument]:
    """S&P 500 constituents. Ranked later by traded value, since the list has no market caps."""
    with urllib.request.urlopen(SP500_CSV_URL, timeout=30) as resp:
        text = resp.read().decode("utf-8")
    out = []
    for row in csv.DictReader(io.StringIO(text)):
        symbol = row["Symbol"].strip()
        out.append(
            Instrument(
                ticker=symbol.replace(".", "-"),
                symbol=symbol,
                name=row["Security"].strip(),
                sector=row.get("GICS Sector"),
                industry=row.get("GICS Sub-Industry"),
            )
        )
    if len(out) < 400:
        raise RuntimeError(f"S&P 500 list looks wrong ({len(out)} rows)")
    return out


def bursa_universe() -> list[Instrument]:
    """Largest Bursa Malaysia equities by market cap, from Yahoo's screener (one call)."""
    import yfinance as yf

    query = yf.EquityQuery("eq", ["region", "my"])
    result = yf.screen(query, sortField="intradaymarketcap", sortAsc=False, size=BURSA_SCREEN_SIZE)
    out = []
    for q in result.get("quotes", []):
        ticker = q.get("symbol", "")
        if not ticker.endswith(".KL") or q.get("quoteType", "EQUITY") != "EQUITY":
            continue
        code = ticker.removesuffix(".KL")
        short = (q.get("shortName") or "").strip()
        long = (q.get("longName") or short or code).strip()
        out.append(
            Instrument(
                ticker=ticker,
                # Yahoo's shortName for KL counters is usually the Bursa short name (e.g. TENAGA).
                symbol=short.upper() if short and len(short) <= 12 else code,
                name=long,
                rank_value=float(q.get("marketCap") or 0.0),
                alt_names=[short],
            )
        )
    if not out:
        raise RuntimeError("Yahoo screener returned no Bursa equities")
    return out


def download_histories(tickers: list[str], period: str = HISTORY_PERIOD) -> dict[str, PriceHistory]:
    """Daily OHLCV + dividends for many tickers, in batched requests. `period` is a yfinance period (9mo, 2y)."""
    import yfinance as yf

    histories: dict[str, PriceHistory] = {}
    for start in range(0, len(tickers), CHUNK):
        chunk = tickers[start : start + CHUNK]
        frame = yf.download(
            chunk,
            period=period,
            interval="1d",
            group_by="ticker",
            auto_adjust=False,
            actions=True,
            threads=True,
            progress=False,
        )
        for ticker in chunk:
            try:
                sub = frame[ticker] if len(chunk) > 1 else frame
                history = _to_history(sub)
            except Exception as e:  # one bad ticker must not sink the chunk
                log.warning("skip %s: %s", ticker, e)
                continue
            if history:
                histories[ticker] = history
    return histories


def _to_history(df) -> PriceHistory | None:
    df = df.dropna(subset=["Open", "High", "Low", "Close"])
    if df.empty:
        return None
    candles, dividends, dates = [], [], []
    for ts, row in df.iterrows():
        dates.append(_as_date(ts))
        volume = row.get("Volume")
        candles.append(
            sa.Candle(
                open=float(row["Open"]),
                high=float(row["High"]),
                low=float(row["Low"]),
                close=float(row["Close"]),
                volume=0.0 if volume is None or math.isnan(volume) else float(volume),
            )
        )
        div = row.get("Dividends")
        if div is not None and not math.isnan(div) and div > 0:
            dividends.append((_as_date(ts), float(div)))
    return PriceHistory(candles=candles, last_bar_date=_as_date(df.index[-1]), dividends=dividends, dates=dates)


def _as_date(ts) -> date:
    return ts.date() if hasattr(ts, "date") else ts
