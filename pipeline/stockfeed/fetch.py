"""Network side of the pipeline: universes and batch price downloads.

Kept small and separate from feed.py so everything else runs without yfinance or pandas.
Request volume per run: 1 screener call for Bursa, 1 CSV download for the US list, batch history
downloads in chunks of CHUNK tickers, 1 fundamentals call per listed stock, and 3 calls for coins.
No proxies, no retries beyond yfinance's own.
"""
from __future__ import annotations

import csv
import io
import json
import logging
import math
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import date, timedelta
from typing import Optional

from . import setup_analyzer as sa
from . import valuation
from .feed import Instrument, PriceHistory

log = logging.getLogger(__name__)

# Open dataset (datahub.io "s-and-p-500-companies"): Symbol, Security, GICS Sector, GICS Sub-Industry.
SP500_CSV_URL = "https://raw.githubusercontent.com/datasets/s-and-p-500-companies/main/data/constituents.csv"
BURSA_SCREEN_SIZE = 250
HISTORY_PERIOD = "9mo"
CHUNK = 100
FUNDAMENTALS_WORKERS = 4
FUNDAMENTALS_PROBE = 10

COINGECKO_URL = "https://api.coingecko.com/api/v3/coins/markets"
COINMETRICS_URL = "https://community-api.coinmetrics.io/v4/timeseries/asset-metrics"
DEFILLAMA_FEES_URL = "https://api.llama.fi/overview/fees?excludeTotalDataChart=true&excludeTotalDataChartBreakdown=true"
USER_AGENT = "daily-stock-feed/1.0"  # CoinGecko refuses requests without a descriptive one
USAGE_HISTORY_DAYS = 180
MVRV_MAX_AGE_DAYS = 7

# Coins with enough free data to be valued: app ticker -> (CoinGecko id, CoinMetrics id, DefiLlama chain).
# PAXG is left out: it tracks gold, so holder cost and network use say nothing about its price.
VALUED_COINS: dict[str, tuple[str, Optional[str], Optional[str]]] = {
    "BTC": ("bitcoin", "btc", None),
    "ETH": ("ethereum", "eth", None),
    "ADA": ("cardano", "ada", None),
    "ALGO": ("algorand", "algo", None),
    "BAT": ("basic-attention-token", "bat", None),
    "BCH": ("bitcoin-cash", "bch", None),
    "CRV": ("curve-dao-token", "crv", None),
    "DOGE": ("dogecoin", "doge", None),
    "LDO": ("lido-dao", "ldo", None),
    "LINK": ("chainlink", "link", None),
    "LTC": ("litecoin", "ltc", None),
    "SNX": ("havven", "snx", None),
    "TRX": ("tron", "trx", "Tron"),
    "UNI": ("uniswap", "uni", None),
    "XLM": ("stellar", "xlm", "Stellar"),
    "XRP": ("ripple", "xrp", "XRPL"),
    "ZEC": ("zcash", "zec", "Zcash"),
    "BNB": ("binancecoin", None, "BSC"),
    "SOL": ("solana", None, "Solana"),
    "AVAX": ("avalanche-2", None, "Avalanche"),
    "NEAR": ("near", None, "Near"),
    "SUI": ("sui", None, "Sui"),
    "HBAR": ("hedera-hashgraph", None, "Hedera"),
    "HYPE": ("hyperliquid", None, "Hyperliquid L1"),
    "INJ": ("injective-protocol", None, "Injective"),
    "ARB": ("arbitrum", None, "Arbitrum"),
    "OP": ("optimism", None, "OP Mainnet"),
    "POL": ("polygon-ecosystem-token", None, "Polygon"),
    "STRK": ("starknet", None, "Starknet"),
    "SEI": ("sei-network", None, "Sei"),
    "TIA": ("celestia", None, "Celestia"),
    "CELO": ("celo", None, "Celo"),
}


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


def fundamentals(tickers: list[str]) -> dict[str, valuation.Fundamentals]:
    """Valuation and quality ratios, one call per stock. Stocks that fail are left out."""
    import yfinance as yf

    def one(ticker: str) -> Optional[valuation.Fundamentals]:
        try:
            return _to_fundamentals(yf.Ticker(ticker).info)
        except Exception as e:  # one bad ticker must not sink the rest
            log.warning("no fundamentals for %s: %s", ticker, e)
            return None

    out = {}
    with ThreadPoolExecutor(FUNDAMENTALS_WORKERS) as pool:
        # If the first few all fail, Yahoo is blocking these calls: stop instead of sending hundreds.
        for batch in (tickers[:FUNDAMENTALS_PROBE], tickers[FUNDAMENTALS_PROBE:]):
            out.update({t: f for t, f in zip(batch, pool.map(one, batch)) if f})
            if not out:
                break
    return out


def _to_fundamentals(info: dict) -> Optional[valuation.Fundamentals]:
    # Prices in one currency over accounts in another give wrong ratios.
    if not info.get("sector") or info.get("currency") != info.get("financialCurrency"):
        return None

    def num(key: str) -> Optional[float]:
        v = info.get(key)
        return float(v) if isinstance(v, (int, float)) and math.isfinite(v) else None

    return valuation.Fundamentals(
        sector=info["sector"],
        industry=info.get("industry"),
        trailing_pe=num("trailingPE"),
        forward_pe=num("forwardPE"),
        price_to_book=num("priceToBook"),
        market_cap=num("marketCap"),
        free_cash_flow=num("freeCashflow"),
        return_on_equity=num("returnOnEquity"),
        debt_to_equity=num("debtToEquity"),
        revenue_growth=num("revenueGrowth"),
        dividend_yield=num("dividendYield"),
        five_year_yield=num("fiveYearAvgDividendYield"),
        payout_ratio=num("payoutRatio"),
    )


def crypto_metrics(today: date) -> dict[str, dict]:
    """On-chain and supply numbers for VALUED_COINS. A source that fails leaves its numbers empty."""
    markets = _try("CoinGecko", _coingecko_markets, {})
    mvrv, addresses = _try("CoinMetrics", lambda: _coinmetrics(today), ({}, {}))
    fees = _try("DefiLlama", _chain_fees, {})
    if not (markets or mvrv or fees):
        raise RuntimeError("no crypto valuation source answered")
    return {
        coin: valuation.coin_metrics(markets.get(gecko), mvrv.get(cm), addresses.get(cm, []), fees.get(chain))
        for coin, (gecko, cm, chain) in VALUED_COINS.items()
    }


def _try(source: str, load, fallback):
    try:
        return load()
    except Exception as e:
        log.warning("%s failed: %s", source, e)
        return fallback


def _get_json(url: str):
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "application/json"})
    with urllib.request.urlopen(request, timeout=60) as resp:
        return json.load(resp)


def _coingecko_markets() -> dict[str, dict]:
    ids = ",".join(gecko for gecko, _, _ in VALUED_COINS.values())
    query = urllib.parse.urlencode({"vs_currency": "usd", "ids": ids, "per_page": 250})
    return {row["id"]: row for row in _get_json(f"{COINGECKO_URL}?{query}")}


def _coinmetrics(today: date) -> tuple[dict[str, float], dict[str, list[float]]]:
    """Latest MVRV (if recent) and daily active addresses, oldest first, by CoinMetrics id."""
    query = urllib.parse.urlencode(
        {
            "assets": ",".join(cm for _, cm, _ in VALUED_COINS.values() if cm),
            "metrics": "CapMVRVCur,AdrActCnt",
            "frequency": "1d",
            "start_time": (today - timedelta(days=USAGE_HISTORY_DAYS)).isoformat(),
            "page_size": 10000,
            # TRX has addresses but no free MVRV; without this the whole request is refused.
            "ignore_unsupported_errors": "true",
        }
    )
    mvrv, addresses = {}, {}
    oldest_mvrv = (today - timedelta(days=MVRV_MAX_AGE_DAYS)).isoformat()
    for row in sorted(_get_json(f"{COINMETRICS_URL}?{query}")["data"], key=lambda r: r["time"]):
        if row.get("CapMVRVCur") and row["time"][:10] >= oldest_mvrv:
            mvrv[row["asset"]] = float(row["CapMVRVCur"])
        if row.get("AdrActCnt"):
            addresses.setdefault(row["asset"], []).append(float(row["AdrActCnt"]))
    return mvrv, addresses


def _chain_fees() -> dict[str, dict]:
    return {p["name"]: p for p in _get_json(DEFILLAMA_FEES_URL)["protocols"] if p.get("protocolType") == "chain"}
