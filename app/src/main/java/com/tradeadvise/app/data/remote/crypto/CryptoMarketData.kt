package com.tradeadvise.app.data.remote.crypto

import com.tradeadvise.app.data.remote.DailySuggestionDto
import com.tradeadvise.app.domain.market.Candle
import com.tradeadvise.app.domain.market.CoinMetrics
import com.tradeadvise.app.domain.market.CryptoValuation
import com.tradeadvise.app.domain.market.SetupAnalyzer
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.ShariahStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.Url
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

// Exchange APIs (public market data, no API key). Calls pass an absolute @Url.

interface BinanceMarketApi {
    @GET
    suspend fun klines(
        @Url url: String,
        @Query("symbol") symbol: String,
        @Query("interval") interval: String,
        @Query("limit") limit: Int,
    ): List<JsonArray>
}

interface BitgetMarketApi {
    @GET
    suspend fun candles(
        @Url url: String,
        @Query("symbol") symbol: String,
        @Query("granularity") granularity: String,
        @Query("limit") limit: Int,
    ): BitgetCandlesResponse
}

@Serializable
data class BitgetCandlesResponse(
    val code: String,
    val msg: String? = null,
    /** Each row: [openTime, open, high, low, close, baseVolume, usdtVolume, quoteVolume], all strings. */
    val data: List<List<String>> = emptyList(),
)

object BinanceHosts {
    /** Market-data-only host first, the main API host as fallback. */
    val ALL = listOf("https://data-api.binance.vision/", "https://api.binance.com/")
    const val KLINES_PATH = "api/v3/klines"
}

object BitgetHosts {
    const val BASE = "https://api.bitget.com/"
    const val CANDLES_PATH = "api/v2/spot/market/candles"
}

enum class CryptoProvider(val label: String) {
    BINANCE("Binance"),
    BITGET("Bitget"),
}

// Parsers

object BinanceKlineParser {
    /** Each kline is [openTime, "open", "high", "low", "close", "volume", closeTime, ...]. */
    fun parse(rows: List<JsonArray>): List<Candle> = rows.map { row ->
        require(row.size >= 7) { "Malformed Binance kline: expected ≥7 fields, got ${row.size}" }
        Candle(
            openTime = row[0].jsonPrimitive.long,
            open = row[1].jsonPrimitive.content.toDouble(),
            high = row[2].jsonPrimitive.content.toDouble(),
            low = row[3].jsonPrimitive.content.toDouble(),
            close = row[4].jsonPrimitive.content.toDouble(),
            volume = row[5].jsonPrimitive.content.toDouble(),
            closeTime = row[6].jsonPrimitive.long,
        )
    }.sortedBy { it.openTime }
}

object BitgetCandleParser {
    private const val DAY_MS = 86_400_000L
    const val OK = "00000"

    /** Bitget returns no close time; a daily candle closes one day after it opens. */
    fun parse(response: BitgetCandlesResponse): List<Candle> {
        check(response.code == OK) { "Bitget error ${response.code}: ${response.msg.orEmpty()}" }
        return response.data.map { row ->
            require(row.size >= 6) { "Malformed Bitget candle: expected ≥6 fields, got ${row.size}" }
            val openTime = row[0].toLong()
            Candle(
                openTime = openTime,
                open = row[1].toDouble(),
                high = row[2].toDouble(),
                low = row[3].toDouble(),
                close = row[4].toDouble(),
                volume = row[5].toDouble(),
                closeTime = openTime + DAY_MS - 1,
            )
        }.sortedBy { it.openTime }
    }
}

// Tracked assets

data class TrackedCryptoAsset(
    /** Base ticker as shown to the user, e.g. "BTC". */
    val base: String,
    val name: String,
    val provider: CryptoProvider,
    val shariahStatus: ShariahStatus,
    val shariahBasis: String,
    /** SC-registered Malaysian exchange where it trades against MYR, or null if not listed there. */
    val malaysiaVenue: String?,
) {
    val exchangeSymbol: String get() = "${base}USDT"
    val displaySymbol: String get() = "$base/USDT"
}

/**
 * Coins tracked on the watchlist. Malaysian availability was taken from Luno Malaysia's MYR
 * markets (api.luno.com tickers), and each ticker was price-checked against its data provider so
 * a same-ticker different token isn't used by mistake. SONIC (ticker collision on Bitget) and TON
 * (no live USDT market on either provider) are deliberately excluded.
 *
 * Shariah status: no market-data API provides it. BTC and ETH carry a status; every other coin is
 * UNVERIFIED until you screen it. Coins confirmed non-Shariah are removed, not listed: AAVE
 * (interest-based lending protocol) was removed for that reason.
 */
object CryptoAssetCatalog {
    const val LUNO_MY = "Luno MY"
    private const val PENDING = "Screening pending"

    private fun luno(
        base: String,
        name: String,
        provider: CryptoProvider = CryptoProvider.BINANCE,
        status: ShariahStatus = ShariahStatus.UNVERIFIED,
        basis: String = PENDING,
    ) = TrackedCryptoAsset(base, name, provider, status, basis, LUNO_MY)

    private fun notOnMyExchange(base: String, name: String, provider: CryptoProvider) =
        TrackedCryptoAsset(base, name, provider, ShariahStatus.UNVERIFIED, PENDING, malaysiaVenue = null)

    val assets: List<TrackedCryptoAsset> = listOf(
        // Available on Luno Malaysia (MYR markets).
        luno("BTC", "Bitcoin", status = ShariahStatus.SHARIAH_COMPLIANT, basis = "Shariah digital-asset screen"),
        luno("ETH", "Ethereum", status = ShariahStatus.SHARIAH_COMPLIANT, basis = "Shariah digital-asset screen"),
        luno("ADA", "Cardano"),
        luno("ALGO", "Algorand"),
        luno("ANKR", "Ankr"),
        luno("APE", "ApeCoin"),
        luno("ARB", "Arbitrum"),
        luno("ATOM", "Cosmos"),
        luno("AVAX", "Avalanche"),
        luno("AXS", "Axie Infinity"),
        luno("BCH", "Bitcoin Cash"),
        luno("BERA", "Berachain"),
        luno("BNB", "BNB"),
        luno("CRV", "Curve DAO"),
        luno("DOGE", "Dogecoin"),
        luno("DOT", "Polkadot"),
        luno("ENS", "Ethereum Name Service"),
        luno("FET", "Artificial Superintelligence Alliance"),
        luno("GRT", "The Graph"),
        luno("HBAR", "Hedera"),
        luno("HNT", "Helium", provider = CryptoProvider.BITGET),
        luno("HYPE", "Hyperliquid"),
        luno("IMX", "Immutable"),
        luno("INJ", "Injective"),
        luno("JUP", "Jupiter"),
        luno("LDO", "Lido DAO"),
        luno("LINK", "Chainlink"),
        luno("LTC", "Litecoin"),
        luno("NEAR", "NEAR Protocol"),
        luno("ONDO", "Ondo"),
        luno("OP", "Optimism"),
        luno("PAXG", "PAX Gold"),
        luno("POL", "Polygon"),
        luno("PYTH", "Pyth Network"),
        luno("RENDER", "Render"),
        luno("SAND", "The Sandbox"),
        luno("SEI", "Sei"),
        luno("SKY", "Sky"),
        luno("SNX", "Synthetix"),
        luno("SOL", "Solana"),
        luno("STRK", "Starknet"),
        luno("SUI", "Sui"),
        luno("TAO", "Bittensor"),
        luno("TIA", "Celestia"),
        luno("TRX", "TRON"),
        luno("UNI", "Uniswap"),
        luno("VIRTUAL", "Virtuals Protocol"),
        luno("XLM", "Stellar"),
        luno("XRP", "XRP"),
        luno("ZRO", "LayerZero"),
        // Requested, but not listed on Luno Malaysia.
        // BAT and NEXO: Luno listing not yet confirmed; move to luno() if it lists them.
        notOnMyExchange("BAT", "Basic Attention Token", CryptoProvider.BINANCE),
        notOnMyExchange("BGB", "Bitget Token", CryptoProvider.BITGET),
        notOnMyExchange("CELO", "Celo", CryptoProvider.BINANCE),
        notOnMyExchange("HTX", "HTX DAO", CryptoProvider.BITGET),
        notOnMyExchange("NEXO", "Nexo", CryptoProvider.BINANCE),
        notOnMyExchange("PI", "Pi Network", CryptoProvider.BITGET),
        notOnMyExchange("WLD", "Worldcoin", CryptoProvider.BINANCE),
    )
}

// Suggestion builder

/** Builds live crypto watchlist suggestions from daily candles on each coin's provider. */
class CryptoSuggestionSource @Inject constructor(
    private val binance: BinanceMarketApi,
    private val bitget: BitgetMarketApi,
    private val clock: Clock,
) {
    suspend fun fetchSuggestions(
        date: LocalDate,
        /** Valuation numbers by ticker ("BTC"); a coin without them is left untagged. */
        metrics: Map<String, CoinMetrics> = emptyMap(),
        assets: List<TrackedCryptoAsset> = CryptoAssetCatalog.assets,
    ): List<DailySuggestionDto> = coroutineScope {
        val gate = Semaphore(MAX_CONCURRENT_REQUESTS)
        val results = assets
            .map { asset -> async { gate.withPermit { attempt { buildSuggestion(asset, date, metrics[asset.base]) } } } }
            .awaitAll()
        val ok = results.mapNotNull { it.getOrNull() }
        if (ok.isEmpty()) {
            val cause = results.firstNotNullOfOrNull { it.exceptionOrNull() }
            throw IOException("Couldn't load crypto market data: ${cause?.message ?: "no data"}", cause)
        }
        // A failed coin is skipped rather than replaced with stale or sample data.
        ok
    }

    /**
     * Fresh candles for one coin, for the pre-trade checklist. [suggestionId] is the watchlist id
     * ("CR-BTCUSDT"). The reference price is the latest trade, from the still-forming daily candle.
     */
    suspend fun fetchOne(suggestionId: String, date: LocalDate): DailySuggestionDto {
        val asset = CryptoAssetCatalog.assets.firstOrNull { "CR-${it.exchangeSymbol}" == suggestionId }
            ?: throw IllegalArgumentException("Unknown crypto asset $suggestionId")
        return buildSuggestion(asset, date)
    }

    private suspend fun buildSuggestion(
        asset: TrackedCryptoAsset,
        date: LocalDate,
        metrics: CoinMetrics? = null,
    ): DailySuggestionDto {
        val candles = fetchCandles(asset)
        require(candles.isNotEmpty()) { "No candles returned for ${asset.exchangeSymbol}" }
        val now = clock.millis()
        val lastPrice = candles.last().close
        // The newest daily candle is still forming; analyse closed candles only.
        val closed = candles.filter { it.closeTime < now }
        // All 200 closed days: Volume Breakout needs 140 (its squeeze looks back 120 days). Tested on this
        // coin list over 2018-2026 at +0.27R a trade (README, "Volume breakouts").
        val analysis = SetupAnalyzer.analyze(closed, lastPrice)
        val valuation = metrics?.let { CryptoValuation.evaluate(it, closed, lastPrice) }
        return DailySuggestionDto(
            id = "CR-${asset.exchangeSymbol}",
            symbol = asset.displaySymbol,
            name = asset.name,
            assetClass = AssetClass.CRYPTO,
            shariahStatus = asset.shariahStatus,
            shariahBasis = asset.shariahBasis,
            setupType = analysis.setupType,
            timeframe = analysis.timeframe,
            referencePrice = analysis.lastPrice,
            keySupport = analysis.keySupport,
            keyResistance = analysis.keyResistance,
            catalystNote = analysis.catalystNote,
            riskWarning = analysis.riskWarning,
            generatedDate = date.toString(),
            dataSource = asset.provider.label,
            malaysiaVenue = asset.malaysiaVenue,
            atr = analysis.atr,
            sma20 = analysis.sma20,
            sma50 = analysis.sma50,
            avgDailyValue = analysis.avgDailyValue,
            volumeRatio = analysis.volumeRatio,
            valuationTag = valuation?.tag,
            valuationNote = valuation?.note,
        )
    }

    /**
     * The last daily candles of a tracked coin ("BTC"), oldest first; the newest is still forming.
     * null when the coin isn't tracked. Used for plan alerts and trade outcomes.
     */
    suspend fun fetchDailyCandles(base: String): List<Candle>? =
        CryptoAssetCatalog.assets.firstOrNull { it.base == base }?.let { fetchCandles(it) }

    private suspend fun fetchCandles(asset: TrackedCryptoAsset): List<Candle> = when (asset.provider) {
        CryptoProvider.BINANCE -> BinanceKlineParser.parse(fetchBinance(asset.exchangeSymbol))
        CryptoProvider.BITGET -> BitgetCandleParser.parse(
            bitget.candles(BitgetHosts.BASE + BitgetHosts.CANDLES_PATH, asset.exchangeSymbol, "1day", CANDLE_LIMIT),
        )
    }

    private suspend fun fetchBinance(symbol: String): List<JsonArray> {
        var lastError: Exception? = null
        for (host in BinanceHosts.ALL) {
            try {
                return binance.klines(host + BinanceHosts.KLINES_PATH, symbol, "1d", CANDLE_LIMIT)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IOException("No Binance hosts configured")
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    companion object {
        /** Enough closed days for the Mayer Multiple, plus the candle that is still forming. */
        private const val CANDLE_LIMIT = CryptoValuation.MAYER_DAYS + 1
        /** Keeps a 55-coin refresh well inside both exchanges' public rate limits. */
        private const val MAX_CONCURRENT_REQUESTS = 6
    }
}
