# TradeAdvise: Pre-Trade Checklist & Daily Watchlist

An Android app that enforces trading discipline for **Bursa Malaysia stocks, US stocks and crypto**. You can't log a trade plan until it passes a mandatory pre-entry checklist and a position-sizing check. Every asset shows its **Shariah-compliance status**, and stocks also show **dividend and AGM labels**.

> **Disclaimer:** For educational and personal-discipline use only. This is not investment advice. The bundled watchlist is illustrative sample data, not live prices, and its Shariah labels are not an official classification. Shariah status can change at each review, so verify it against the latest SC SAC list (Bursa) or your chosen screening method before trading.

## Features

- **Daily watchlist.** Trade setups for each market, with filter chips for market (All / Bursa / US / Crypto) and attributes (Shariah Only, Dividend Stocks, AGM Announced). Each card shows a Shariah badge, the setup type and timeframe, support and resistance, a catalyst and a risk warning. Stock cards also show the dividend yield, ex-dividend date and AGM date. Pull down to refresh, or tap the refresh icon.
- **Pre-trade checklist gatekeeper.** A summary banner shows the asset's Shariah, dividend and AGM details. A calculator takes capital, risk % (slider), entry, stop-loss and take-profit, and shows the results live:
  - Risk amount = capital × risk % / 100
  - Position size = risk amount / |entry − stop|. Bursa sizes round down to 100-share board lots. US sizes round down to 4 decimal places and crypto sizes to 6.
  - Risk-to-reward ratio, with long or short worked out from which side of entry the stop is on

  **Approve & Log Trade Plan** stays locked until all of these are true:
  - every mandatory checklist item is ticked
  - the stop-loss is not equal to entry
  - risk is 2% or less
  - R:R is at least 1:2
  - the take-profit is on the profit side
  - the position size is above zero

  A plan that fails can still be saved as a **draft**, which lowers your discipline rate.
- **Trade journal.** Shows every plan with its sizing, R:R, the Shariah, dividend and AGM labels recorded when it was logged, and the checklist as it was ticked. The header shows total plans, average planned R:R and **discipline rate**, which is the share of plans where every mandatory item was ticked. You can mark a plan executed, cancel it or delete it.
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

## Connecting a live watchlist API

The app uses `MockWatchlistDataSource` by default, which simulates network latency and returns the sample setups. To switch to a real backend, edit `app/build.gradle.kts`:

```kotlin
buildConfigField("String", "WATCHLIST_BASE_URL", "\"https://your-api.example.com/\"")
buildConfigField("boolean", "USE_MOCK_WATCHLIST", "false")
```

The backend must serve `GET v1/watchlist/daily?date=yyyy-MM-dd` and return a JSON array matching `DailySuggestionDto` (see `data/remote/WatchlistRemote.kt`). Enum fields use their names, for example `"assetClass": "MY_STOCK"` and `"shariahStatus": "SHARIAH_COMPLIANT"`. Dividend and AGM fields are ignored for `CRYPTO`.

## Customising the rules

- **Thresholds:** `MAX_RISK_PERCENT`, `MIN_RISK_REWARD` and `BURSA_LOT_SIZE` are in `domain/trade/PositionSizingCalculator.kt`. The ex-dividend and AGM warning windows are in `TradeGatekeeper.kt`.
- **Default checklist:** `data/local/DefaultChecklistRules.kt`. These are seeded when the database is first created and restored by **Reset** on the Checklist Rules screen.
