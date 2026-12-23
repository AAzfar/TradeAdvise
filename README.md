# TradeAdvise: Pre-Trade Checklist & Daily Watchlist

An Android app that enforces trading discipline for **Bursa Malaysia stocks, US stocks and crypto**. You can't log a trade plan until it passes a mandatory pre-entry checklist and a position-sizing check. Every asset shows its **Shariah-compliance status**, and stocks also show **dividend and AGM labels**.

> **Disclaimer:** For educational and personal-discipline use only. This is not investment advice. Crypto and US setups are calculated automatically from live market data (Binance / Bitget, Financial Modeling Prep); Bursa setups are illustrative sample data. Shariah labels are not an official classification. Shariah status can change at each review, so verify it against the latest SC SAC list (Bursa) or your chosen screening method before trading.

## Features

- **Daily watchlist.** Trade setups for each market, with filter chips for market (All / Bursa / US / Crypto) and attributes (Shariah Only, Dividend Stocks, AGM Announced, Undervalued). Each card shows a Shariah badge, the setup type and timeframe, support and resistance, a catalyst and a risk warning. Stock cards also show the dividend yield, ex-dividend date and AGM date. Pull down to refresh, or tap the refresh icon.
- **Search.** The box above the filters finds a stock or coin by symbol, name or Bursa code (for example `BTC`, `Tenaga` or `5347`). A search covers every tracked asset, not only today's picks, so you can look up something with no setup today; the market and Shariah/dividend/AGM filters still apply. Exact symbol matches come first, then symbols that start with the text, then names, with the ranking breaking ties.
- **Ranked picks.** The watchlist is ordered from the most to the least attractive setup, with Bursa, US and crypto mixed together. Each card shows its rank, a **Buy setup** or **Wait** label, the 0–3 setup score, reward:risk and upside. Buy setups come first: these are the cards the checklist's trade signal would call a buy (trigger, uptrend, stop within 3 ATR, R:R of at least 1:1.5, or a volume breakout). Volume breakouts lead the buy setups (see "Volume breakouts" below). Within each group, cards are ordered by score × 2 + R:R (capped at 4), +1 for a trigger, +0.5 for Shariah-compliant, −0.5 for a projected target, −2 for a breakout (breakouts did worst in the backtest) and −2 for a Bursa buy setup (Bursa buy setups lost money in the backtest while US ones didn't; with this, the top 3 buy setups averaged +0.04R instead of −0.05R, within the noise but in the right direction). A Bursa buy setup still ranks above any card that isn't a buy setup, and Bursa volume breakouts are exempt from the penalty. The ranking measures how clean a setup is, not expected profit. See `domain/trade/PickRanking.kt`.
- **Undervalued tag.** Stocks and coins that look cheap *and* healthy get a green **Undervalued** badge with the numbers behind it. Ones that are cheap but shrinking get an amber **Value trap risk** badge with the reason. The **Undervalued** chip filters to the green ones; add *All Categories* to include those with no trade setup today. The tag doesn't change the ranking, the trade signal or the checklist. See "Undervalued tag" below.
- **Stale feed warning.** If the daily stock feed stops updating, an amber card at the top of the watchlist says which market is behind and since when, for example "Bursa data is from Fri 11 Dec, 3 trading days behind." A market's close is expected by 19:00 local time (Malaysia for Bursa, New York for the US), after the feed's scheduled builds. Public holidays aren't known, so a single missing session isn't reported; two or more are. Crypto and sample data are not checked. See `domain/trade/FeedFreshness.kt`.
- **Track record.** Above the cards, one line says how buy setups have done over the past year, for example "Buy setups have averaged −0.02R per trade over the past year (backtest, 995 trades)", with the share that hit target or were stopped, the result per market and the volume breakouts' own result. It's green when the average is above zero and amber otherwise. It comes from the weekly Ranking check (see below), is cached for offline use, and is before trading costs. If the check ran with a different stop, R:R or volume breakout rule than the app uses, the line says so.
- **Pre-trade checklist gatekeeper.** A summary banner shows the asset's Shariah, dividend and AGM details. A calculator takes capital, risk % (slider), entry, stop-loss and take-profit, and shows the results live:
  - Risk amount = capital × risk % / 100
  - Position size = risk amount / |entry − stop|. Bursa sizes round down to 100-share board lots. US sizes round down to 4 decimal places and crypto sizes to 6.
  - Risk-to-reward ratio, with long or short worked out from which side of entry the stop is on

  **Approve & Log Trade Plan** stays locked until all of these are true:
  - every mandatory checklist item is ticked
  - the stop-loss is not equal to entry
  - risk is 2% or less
  - R:R is at least 1:1.5
  - the take-profit is on the profit side
  - the position size is above zero

  A plan that fails can still be saved as a **draft**, which lowers your discipline rate.
- **Alerts.** The bell on the watchlist turns two notifications on or off. **Morning buy setups:** after the 08:00 refresh, how many buy setups there are and the top 3 (nothing on a day with none). **Plan price alerts:** for approved and executed plans, entry reached, stop hit and target reached, each sent once per plan. Crypto plans are checked about every 15 minutes against the latest trade; stock plans use the last close from the watchlist, so they're checked after each refresh, and a stock that isn't on the watchlist can't be checked. The app asks for notification permission once on first launch (Android 13+); the bell dialog offers it again.
- **Trade journal.** Shows every plan with its sizing, R:R, the Shariah, dividend and AGM labels recorded when it was logged, and the checklist as it was ticked. The header shows total plans, average planned R:R and **discipline rate**, which is the share of plans where every mandatory item was ticked. You can mark a plan executed, cancel it or delete it.
- **Trade results, recorded automatically.** Once a plan is marked executed, the app records when it reaches its stop or target, with the exit price and the result in R (multiples of the planned risk: +2R won twice the risk, −1R lost it). The journal header shows closed trades, win rate and average R per trade, split by market. Crypto uses daily candles after the execution day plus the latest trade; stocks use the last closed daily bar from the feed, so a day the watchlist wasn't refreshed is missed. A gap through a level exits at the open, and a day that touches both levels counts as stopped out. Trades closed by hand at other prices aren't tracked.
- **Checklist rules.** Universal rules plus extra rules for each market, grouped into Risk & Sizing, Setup & Liquidity, Catalysts & Discipline, and Shariah & Corporate Events. You can add, edit, delete and reorder rules, switch mandatory on or off, and reset to the defaults.
- **Daily background refresh.** A WorkManager job refreshes the watchlist every day at 08:00 local time, before Bursa's pre-open. It needs a network connection and retries with backoff if it fails.

## Tech stack

| Layer | Choice |
|---|---|
| Language | Kotlin 1.9.22, Coroutines & Flow |
| UI | Jetpack Compose, Material 3 (dark theme by default) |
| Architecture | MVVM, one-way data flow (`StateFlow` UI state) |
| Persistence | Room 2.6 (works offline; seeded on first launch) |
| Background | WorkManager 2.9 + Hilt worker factory |
| Networking | Retrofit 2.11 + OkHttp + kotlinx.serialization |
| DI | Hilt 2.50 (KSP) |
| Navigation | Navigation Compose |

minSdk 26 · targetSdk / compileSdk 34 · AGP 8.2.2 · Gradle 8.2

## Project structure

```
app/src/main/java/com/tradeadvise/app/
├── domain/
│   ├── model/          # Enums (AssetClass, ShariahStatus, RuleCategory, TradeStatus) and domain models
│   ├── repository/     # Repository interfaces
│   └── trade/          # PositionSizingCalculator + TradeGatekeeper (pure Kotlin, unit-tested)
├── data/
│   ├── local/          # Room entities, DAOs, AppDatabase, seed callback, default checklist rules
│   ├── remote/         # Retrofit API, DTOs, mock + live data sources, sample market data
│   ├── mapper/         # Entity <-> domain <-> DTO mappers
│   └── repository/     # Repository implementations
├── di/                 # Hilt modules
├── worker/             # DailyWatchlistWorker + scheduling
└── ui/
    ├── watchlist/      # Home / daily watchlist
    ├── checklist/      # Pre-trade checklist gatekeeper
    ├── journal/        # Trade journal & stats
    ├── settings/       # Checklist rule management
    ├── components/     # Shariah / dividend / AGM / status badges
    ├── navigation/     # NavHost, bottom navigation, checklist route arguments
    ├── theme/          # Colours, typography
    └── util/           # Formatters
```

## Building

Requirements: **JDK 17** and the Android SDK (platform 34). Gradle 8.2 does not run on newer JDKs such as 21 or 25.

```bash
# Point Gradle at your SDK (not committed)
echo "sdk.dir=$HOME/Android/Sdk" > local.properties

export JAVA_HOME=/path/to/jdk-17
./gradlew assembleDebug          # APK -> app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # unit tests for the sizing engine and gatekeeper
```

Or open the project in Android Studio and run the `app` configuration.

### Debug APK from GitHub

`.github/workflows/debug-apk.yml` runs the unit tests and builds the debug APK on every push to `main` that touches the app, then publishes it as the **debug-latest** pre-release. The download link never changes:

```
https://github.com/OWNER/REPO/releases/download/debug-latest/app-debug.apk
```

- **Signing.** Android installs an update over the existing app only if both are signed with the same key. Put your local debug key in the `DEBUG_KEYSTORE_BASE64` secret so GitHub builds and local builds match: `base64 -w0 ~/.android/debug.keystore | gh secret set DEBUG_KEYSTORE_BASE64`. Without it, each build gets a new key and the phone must uninstall the app (deleting its journal) first.
- **Data.** The build uses the public stock feed (`vars.STOCK_FEED_URL`, or the `feed` branch of `FEED_REPO` or this repo). It never includes an FMP key, because anyone who downloads a public release can extract it.

## Live crypto data (Binance / Bitget)

Crypto cards are **live by default**. The app tracks **54 coins**:
- **50 coins available on Luno Malaysia**, an SC-registered exchange. The list is taken from its MYR markets, minus AAVE, which was removed as non-Shariah (interest-based lending).
- **BGB, HTX, PI and WLD**, which are tracked on request but **are not listed on Luno Malaysia**. Their cards show a "Not on Luno MY" badge, and the pre-trade checklist warns about it.

Two coins on Luno's MYR markets are excluded:
- **SONIC:** Bitget's `SONICUSDT` is priced about 65% away from Luno's SONIC, so it appears to be a different token with the same ticker.
- **TON:** neither exchange currently trades `TONUSDT`.

`CryptoSuggestionSource` pulls the last 201 daily candles for each coin. Setups use the latest 120; the rest are for the Mayer Multiple. This needs no API key.
- **Binance** is the source for most coins. It tries `data-api.binance.vision` first and falls back to `api.binance.com`.
- **Bitget** is the source for coins Binance doesn't list: BGB, HTX, PI, and HNT, whose Binance market is no longer trading.

Each coin was checked against its Luno MYR price so that the same ticker on another exchange isn't a different token. Requests run 6 at a time, which keeps a full refresh well inside both exchanges' public rate limits.

From the **closed** candles, `domain/market/SetupAnalyzer.kt` works out:

- **Support / resistance:** the nearest 3-bar swing low below price and the nearest swing high above it. If there isn't one, it uses the recent range. If price is at its range highs, resistance is projected at 3 × ATR above price, and the card says it is projected.
- **Setup type**, checked in this order:
  - Volume Breakout: the last close is above the prior 20-day high on at least 1.5× its 20-day average volume, and either ADX (14) is above 25 or yesterday's Bollinger bandwidth was in the lowest fifth of the last 120 days (a squeeze). Needs 140 daily candles; the app analyses each coin's last 200 closed days, so a coin listed under 140 days ago can't show it.
  - Breakout Above Resistance: the last close is above the prior 20-day high
  - Pullback in Uptrend: price is above the 50-day average and within 1 ATR of the 20-day average
  - Support Bounce: price is within 1.5 ATR of support after a green day
  - otherwise Range: No Clear Trigger
- **Catalyst note / risk warning**, written automatically: 7-day change, yesterday's volume against its 20-day average, position against the 50-day average, and ATR as a % of price.

The coin list, each coin's data provider, Malaysian availability and Shariah status are all in `CryptoAssetCatalog` in `data/remote/crypto/CryptoMarketData.kt`. You maintain it by hand, because no market-data API provides Shariah status. Only BTC and ETH (compliant) have a status set. **Every other coin is marked Unverified** until you screen it.

Each card is marked with its data source (**Live · Binance**, **Live · Bitget**, **Live · FMP**) or **Sample**. The watchlist refreshes itself when opened if its data is more than an hour old or is the first-launch sample data. If no coin can be fetched, the cached list stays and a message is shown. If one coin fails, it is left out; it is never filled in with sample data.

To go fully offline, set `USE_LIVE_DATA` to `false` in `app/build.gradle.kts`. To check every coin against the live APIs by hand:

```bash
LIVE_CRYPTO=1 ./gradlew testDebugUnitTest --tests '*CryptoLiveSmokeTest*'
```

## Non-Shariah assets are excluded

Assets confirmed non-Shariah never appear on the watchlist. That covers:
- the AAVE coin
- the conventional-bank sample stocks MAYBANK, PBBANK and JPM
- any US stock in an excluded industry

The repository also drops any row marked Non-Shariah, whatever its source, including data cached before an update. **Unverified** assets still appear, so you can screen them yourself; use the **Shariah Only** filter to see only confirmed-compliant ones. A Non-Shariah symbol typed into a manual trade plan still gets a warning.

## Live US stocks: top 200 (Financial Modeling Prep)

With an FMP API key, the US tab shows the **200 largest US-listed companies by market cap that aren't confirmed non-Shariah**:
- ETFs and funds are left out.
- Companies that fail the industry screen below are left out, and the next largest fill their places.
- Companies with more than one share class appear once (GOOGL or GOOG, not both).
- The list is rebuilt from FMP's company screener each day.

Each stock gets the same daily-candle setup analysis as crypto, plus:
- **Dividend:** yield worked out from the last annual dividend and the price.
- **Ex-dividend date:** the next one, from FMP's dividend calendar.
- **Next earnings date:** from FMP's earnings calendar. The card warns when earnings fall within 14 days.

FMP has no AGM data, so US cards show **"AGM: no data"**.

**Setup:** get a free key from financialmodelingprep.com and add it to `local.properties`, which is not committed:

```properties
fmp.apiKey=YOUR_KEY
```

Then rebuild. Without a key, US cards fall back to sample data. Anything built into an APK can be extracted by whoever has a copy. Keep the key on a free plan, or move FMP calls to a backend before distributing the app.

**Call budget:** a full US refresh costs about 203 calls:
- 1 screener call
- 2 calendar calls
- 1 price-history call for each of the 200 stocks

FMP's free plan is about 250 calls a day; check your plan. US data is therefore fetched **at most once per day**. Later refreshes reuse the cached US list and only update crypto. If FMP fails or the call limit is hit, the US list keeps its last good data and the watchlist shows which market wasn't updated. The other markets still refresh.

**Shariah, using industry only:** companies in conventional banking, insurance, mortgage finance, alcohol, tobacco or gambling are **removed**, based on FMP's industry field. Every remaining company is **Unverified** ("Industry screen OK · ratios unchecked"). The financial-ratio part of a Shariah screen (debt, interest income, cash) is not done.

FMP's documentation couldn't be read while building this, so the client tolerates missing or extra fields. To confirm the real response formats with about 6 calls:

```bash
FMP_API_KEY=YOUR_KEY ./gradlew testDebugUnitTest --tests '*FmpLiveSmokeTest*'
```

## Daily stock feed: Bursa + US (GitHub Actions)

The app does not call a stock API for each of hundreds of stocks. A scheduled job builds **one file**, `daily_suggestions.json`, and the app downloads it with a single request per refresh.

**What the job does** (`pipeline/`, run by `.github/workflows/stock-feed.yml`, weekdays at 17:30 and 05:30 MYT):
1. **Universe.** Bursa: the 200 largest counters by market cap, from Yahoo's screener (one call). US: the S&P 500 list (open dataset), ranked by 50-day average traded value, top 200.
2. **Shariah filter.** Confirmed non-Shariah counters are removed, so each market ends up with fewer than 200.
3. **Prices.** 9 months of daily OHLCV and dividends for every remaining stock, downloaded in batches of 100 with `yfinance`.
4. **Setups.** The same analysis the app uses for crypto, plus a 0–3 score: near support, above the 50-day average, volume surge. Rows are ordered by score. `pipeline/stockfeed/setup_analyzer.py` is a port of `SetupAnalyzer.kt`; change both together.
5. **Valuation.** One fundamentals call per stock for the undervalued tag, plus three calls for the coins' on-chain and supply numbers. If these fail, the feed is still published, without tags.
6. **Publish.** The JSON is force-pushed to the `feed` branch.

A market that fails is written with its error and no rows. The app then keeps that market's cached rows and shows which market wasn't updated.

**Shariah screening.**
- **Bursa:** the SC Malaysia SAC list decides. Listed counters are **Shariah-compliant**, and every other counter is removed. Two files are used:
  - `pipeline/data/bursa_shariah.csv` holds the SAC list of Shariah-compliant securities, currently the 27 November 2026 edition with 914 counters.
  - `pipeline/data/bursa_shariah_extra.csv` holds what that list leaves out: the Islamic REITs (Axis, Al-'Aqar, Al-Salam, AME, KLCC stapled) and the Islamic business trust (Prolintas).
- **Updating Bursa each May and November:** download the new PDF from [sc.com.my](https://www.sc.com.my/development/icm/shariah-compliant-securities) and run `python3 tools/sc_list_to_csv.py list.pdf data/bursa_shariah.csv <effective-date>` in `pipeline/`. The tool refuses to write if its row count differs from the PDF's own total. Then check the extras file against the SC's REIT list. If `bursa_shariah.csv` ever has no rows, a fallback removes conventional banks, insurers, brewers, tobacco and gaming counters, and the rest show as **Unverified**.
- **US:** an industry screen on the GICS sub-industry, the same as the FMP route. Survivors are **Unverified** (ratios not checked).

**Not in the feed:** upcoming ex-dividend dates and AGM dates. They need per-company announcements, so cards show "AGM: no data". Whether a stock paid a dividend in the last 12 months, and its trailing yield, are included.

**Data source caveat:** Yahoo has no official API, and its terms restrict automated use. The job is modest in volume (about 7 batch requests plus one fundamentals request per listed stock, around 340 a run, twice a day, from one runner) and is for personal use. If Yahoo blocks GitHub's runners or changes its endpoints, the run fails and the app keeps the last good data. `pipeline/stockfeed/fetch.py` is the only file that would need changing to move to a licensed source.

**Setup.**
1. Push the repo. Under **Actions**, run **Daily stock feed** once by hand (*Run workflow*).
2. The app needs to read the file without credentials. In a **public** repo, use the `feed` branch of the same repo. In a **private** repo, publish to a separate public repo: create one, set the repository variable `FEED_REPO` to `owner/name`, and add a secret `FEED_TOKEN` (a fine-grained token with Contents: write on that repo).
3. Add the URL to `local.properties` and rebuild:

```properties
stocks.feedUrl=https://raw.githubusercontent.com/OWNER/REPO/feed/daily_suggestions.json
```

With a feed URL set, it supplies both stock markets and FMP isn't used. Without one, the app behaves as before (FMP for US if a key is set, sample data otherwise).

**Local run and tests:**

```bash
cd pipeline
python -m unittest discover -s tests          # offline, no dependencies
pip install -r requirements.txt
python build_feed.py --out out/daily_suggestions.json
```

## Undervalued tag

A stock or coin needs **at least two** "cheap" measures and must pass **every** check. Missing data never counts in its favour, so no badge means "not cheap" or "not enough data".

**Stocks** (`pipeline/stockfeed/valuation.py`, from Yahoo fundamentals):

| Cheap when | Rule |
|---|---|
| P/E | At least 20% below the median of its peers |
| PEG | Below 1, using forecast growth of 5–40% (higher is usually a rebound from a bad year) |
| P/FCF | At least 20% below the median of its peers; not used for financials |
| P/B | Below 1; financials, property, utilities, energy, materials and industrials only |
| Dividend yield | At least 3%, 20% above its own 5-year average, with a payout of 80% or less |

- **Peers** are the tracked stocks in the same market and industry, or the same sector if there are fewer than 5.
- **Cyclicals** (energy, materials, semiconductors, computer hardware, plantations): P/E, PEG and P/FCF count as one measure, because they all look cheap at an earnings peak.
- **Checks:** ROE of 12% or more, debt/equity of 100% or less, positive free cash flow, and revenue and forecast earnings not falling. Debt and cash flow aren't judged for financials.
- **Value trap risk** replaces the tag when latest-quarter revenue is down more than 1% on the year, free cash flow is negative, or earnings are forecast to fall more than 10%. High debt or a low ROE only blocks the tag.

**Coins** (`domain/market/CryptoValuation.kt`, worked out on the phone from its candles plus numbers in the feed):

| Cheap when | Rule | Source |
|---|---|---|
| MVRV | 1.0 or below | CoinMetrics community API |
| Mayer Multiple | Price below its 200-day average; market cap of $1 billion or more | Binance / Bitget |
| Use growing, price not | Active addresses (or network fees) up 5% or more on their longer average, price up no more than 5% in 30 days | CoinMetrics, DefiLlama |

- **Checks:** at least 70% of the fully diluted supply is circulating (CoinGecko), and network use hasn't fallen more than 20%. Failing either shows **Value trap risk**.
- 31 coins have enough free data to be tagged (`VALUED_COINS` in `fetch.py`). Coin numbers over 7 days old are ignored.

**Limits.** The thresholds are judgement calls and **haven't been backtested**: free sources don't give past fundamentals. In a broad crypto downturn many large coins pass at once, because MVRV and the Mayer Multiple fall together. Not included, for lack of a free source: P/E against its own 5-year average, NVT and developer activity. No DCF or dividend discount value is calculated.

## Does the ranking work? (Ranking check)

`pipeline/stockfeed/ranking.py` is a Python copy of the app's ranking (`PickRanking.kt` plus the buy-setup rule in `TradeSignal.kt`); change both together. Each feed run saves its ranked stock picks to the `history` branch (`picks/<date>_<market>.csv`). Every Saturday the **Ranking check** workflow tests them and writes `history/report.md`: each pick is bought at its close with the app's stop and target, and judged on the first level hit within 10 trading days. The report compares buy setups with the rest and rank buckets (1–10, 11–25, …) by win rate and average R.

Recorded history needs a few weeks to mean anything. For an answer now, run **Ranking check** by hand with `backtest_days` (for example 60): it rebuilds past picks from price history and writes `history/backtest.md`. The backtest uses today's universe and Shariah list, so it's slightly optimistic. Crypto isn't included, because it's ranked on the phone.

The weekly run also backtests the last 250 trading days and writes `history/track_record.json`, which the watchlist's track-record line reads. It counts buy setups only, one open position per stock at a time. The app finds it next to the feed (`…/history/track_record.json` on the same repo); set `stocks.trackRecordUrl` in `local.properties` to override, for example when the feed is published to a separate repo. The repo must be public for the phone to read it.

The current stop (0.5 × ATR) and minimum R:R (1:1.5) were chosen from a 250-day backtest (Dec 2025 – Nov 2026, before costs): buy setups averaged −0.08R with the old 0.25 × ATR stop and 1:2 minimum, and −0.02R with the new rule. Bursa was negative under every rule tried, and the last quarter was a falling market. That is not an edge: treat the ranking as a filter for clean setups, not a profit forecast.

### Volume breakouts

Tested on Bursa's top 200 and the S&P 500, Jan 2022 – Nov 2025 (out of sample: the rule came from a general trading guide, not from fitting this data), one position per stock at a time, before costs:

| Rule | Trades | Avg R | Bursa | US | 2022 | 2023 | 2024 | 2025 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Buy setups before this change | 4,661 | +0.02 | −0.05 | +0.06 | −0.12 | +0.04 | +0.19 | −0.07 |
| Volume breakout (stop 1 × ATR under the broken level, 3R target, 20 days) | 2,819 | +0.11 ±0.03 | +0.13 | +0.10 | +0.01 | +0.11 | +0.24 | +0.04 |

It was the only rule tried that was positive in every year and in both markets.

On crypto, the same rule unchanged, tested on the app's 54 coins over each coin's full Binance or Bitget daily history (2018 – Dec 2026, entries at the daily close, 20 calendar days):

| Rule | Trades | Avg R | BTC + ETH | Other coins | Losing years |
|---|---:|---:|---:|---:|---|
| Crypto buy setups before this change | 1,542 | −0.07 | +0.22 | −0.09 | 6 of 10 |
| Volume breakout | 1,265 | +0.27 ±0.05 | +0.31 | +0.26 | 2018 (−0.55, 14 trades), 2022 (−0.34) |

It lost in the two bear markets and made money in every other year. Fees matter little (the median stop is 10.5% away, so 0.2% round-trip fees cost about 0.02R), but survivorship bias is larger than for stocks: the list is today's surviving coins. Its plan is part of the rule: `keySupport` is the broken level, `keyResistance` the 3R target, and the card labels them "Broken level" and "Target (3R)". It has no trend filter and no stop cap: adding the app's uptrend filter gave more per trade but lost in 2022 (−0.11R) and cut trades by a quarter, and a 3 ATR stop cap made it slightly worse. Caveats: the test uses today's universe (survivorship bias), and costs of roughly 0.05–0.1R a trade take much of the edge. The 20-day time exit is in the plan, but the app records outcomes only at the stop or the target: sell on the date in the plan notes yourself. For crypto that date is 20 calendar days out, at the 00:00 UTC daily close.

```bash
cd pipeline
python evaluate_ranking.py --backtest-days 60 --out out/backtest.md
python evaluate_ranking.py --backtest-days 250 --out out/backtest.md --track-record out/track_record.json
python evaluate_ranking.py --history ../history --out out/report.md
```

## Automated pre-trade checklist and trade signal

Opening the checklist from a watchlist card loads market data for that counter or coin:
- **Crypto:** fresh daily candles and the latest price from Binance or Bitget, fetched when the screen opens. The refresh button reloads them.
- **Stocks:** the last close from the daily stock feed. The phone has no intraday stock quotes, so the screen labels the data "Last close".

**Trade signal.** A rule-based, long-only plan:
- **Buy setup:** a breakout, pullback or support bounce in an uptrend, with at least 1:1.5 reward to resistance from the current price; or a volume breakout, with its own plan (stop 1 × ATR under the broken level, target 3R, sell at the close after 20 trading days), no trend filter and no stop cap.
- **Wait:** no trigger, no uptrend, the stop would be too far, or the reward is too small. The card shows the better entry that would give 1:1.5, and never an entry above the market.
- **Avoid:** not Shariah-compliant.

The stop sits 0.5 × ATR below support and the target at resistance. Prices are rounded to valid ticks (Bursa tick sizes, cents, or 5 significant figures for crypto). **Apply** copies the plan into the calculator, where every number can still be edited; for a volume breakout it also adds the time exit date to the plan notes. The signal never approves a trade: the checklist gate does.

**Auto-checks.** These default rules are evaluated from data, and the evidence is shown under each one:

| Rule | Passes when |
|---|---|
| Risk per trade ≤ 2% | The risk slider is at or under 2% |
| Stop at the invalidation level | Stop is below support, by at most 1 ATR (plus one tick for rounding) |
| Setup matches a playbook pattern | Today's setup is not "Range: No Clear Trigger" |
| Higher-timeframe trend aligned | Price and the 20-day average are above the 50-day average; always for a volume breakout, whose ADX or squeeze test replaces it |
| Liquidity adequate / exchange liquidity | Position value is at most 1% of the 20-day average daily turnover |
| Shariah status / SC SAC list | Status is Shariah-compliant from a list (Unverified asks you to check manually) |
| Ex-dividend date reviewed | The next ex-date is more than 10 days away (no data asks you to check manually) |

- **Passed and failed checks are locked:** the data decides them, not a tap.
- **A failed mandatory check blocks the gate,** and the reason is shown.
- **Judgement rules stay manual:** news calendar, loss limits, revenge trading, token unlocks and so on.
- **Edited rules become manual.** The automatic check could contradict your new wording.
- **The journal keeps the evidence:** a logged plan stores the evidence behind each auto-check.

## Connecting a live watchlist API

To serve every market from your own backend, edit `app/build.gradle.kts`:

```kotlin
buildConfigField("String", "WATCHLIST_BASE_URL", "\"https://your-api.example.com/\"")
buildConfigField("boolean", "USE_MOCK_WATCHLIST", "false")
```

The backend must serve `GET v1/watchlist/daily?date=yyyy-MM-dd` and return a JSON array matching `DailySuggestionDto` (see `data/remote/WatchlistRemote.kt`). Enum fields use their names, for example `"assetClass": "MY_STOCK"` and `"shariahStatus": "SHARIAH_COMPLIANT"`. Dividend and AGM fields are ignored for `CRYPTO`.

## Customising the rules

- **Thresholds:** `MAX_RISK_PERCENT`, `MIN_RISK_REWARD` and `BURSA_LOT_SIZE` are in `domain/trade/PositionSizingCalculator.kt`. The ex-dividend and AGM warning windows are in `TradeGatekeeper.kt`.
- **Default checklist:** `data/local/DefaultChecklistRules.kt`. These are seeded when the database is first created and restored by **Reset** on the Checklist Rules screen.
