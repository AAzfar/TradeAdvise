package com.tradeadvise.app.data.remote.stocks

import com.tradeadvise.app.BuildConfig
import com.tradeadvise.app.data.remote.DailySuggestionDto
import com.tradeadvise.app.domain.market.Candle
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
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.Response
import retrofit2.HttpException
import retrofit2.http.GET
import retrofit2.http.QueryMap
import retrofit2.http.Url
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import javax.inject.Inject

// Transport

/**
 * Financial Modeling Prep "stable" REST API. Responses are read as raw JSON because FMP can answer
 * an error with HTTP 200 and an {"Error Message": "..."} object instead of the expected array.
 */
interface FmpApi {
    @GET
    suspend fun get(@Url url: String, @QueryMap params: Map<String, String>): JsonElement
}

object FmpEndpoints {
    const val HOST = "financialmodelingprep.com"
    private const val BASE = "https://$HOST/stable/"
    const val SCREENER = BASE + "company-screener"
    const val HISTORICAL_EOD = BASE + "historical-price-eod/full"
    const val DIVIDENDS_CALENDAR = BASE + "dividends-calendar"
    const val EARNINGS_CALENDAR = BASE + "earnings-calendar"
}

/**
 * Adds the API key to FMP requests only. Register it after the logging interceptor so the key
 * never appears in logcat.
 */
class FmpApiKeyInterceptor(private val apiKey: String) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (apiKey.isBlank() || request.url.host != FmpEndpoints.HOST) return chain.proceed(request)
        val url = request.url.newBuilder().addQueryParameter("apikey", apiKey).build()
        return chain.proceed(request.newBuilder().url(url).build())
    }
}

class FmpException(message: String) : IOException(message)

// Wire models (every field optional: the shapes are parsed defensively)

@Serializable
data class FmpScreenerRow(
    val symbol: String,
    val companyName: String? = null,
    val marketCap: Double? = null,
    val sector: String? = null,
    val industry: String? = null,
    val price: Double? = null,
    val lastAnnualDividend: Double? = null,
    val exchangeShortName: String? = null,
    val exchange: String? = null,
    val isEtf: Boolean? = null,
    val isFund: Boolean? = null,
    val isActivelyTrading: Boolean? = null,
)

@Serializable
data class FmpEodBar(
    val date: String,
    val open: Double? = null,
    val high: Double? = null,
    val low: Double? = null,
    val close: Double? = null,
    val volume: Double? = null,
)

/** Calendar entry: for dividends, "date" is the ex-dividend date. */
@Serializable
data class FmpCalendarEvent(
    val symbol: String,
    val date: String? = null,
)

object FmpParser {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }

    /** Unwraps FMP's error object, and the legacy {"historical": [...]} wrapper, into a JSON array. */
    fun asArray(element: JsonElement, historicalKey: String? = null): JsonArray = when (element) {
        is JsonArray -> element
        is JsonObject -> {
            val error = element["Error Message"] ?: element["error"] ?: element["message"]
            when {
                error != null -> throw FmpException(error.jsonPrimitive.content)
                historicalKey != null && element[historicalKey] is JsonArray -> element[historicalKey] as JsonArray
                else -> throw FmpException("Unexpected FMP response: ${element.keys.take(5)}")
            }
        }
        else -> throw FmpException("Unexpected FMP response type")
    }

    fun screener(element: JsonElement): List<FmpScreenerRow> =
        json.decodeFromJsonElement(ListSerializer(FmpScreenerRow.serializer()), asArray(element))

    fun events(element: JsonElement): List<FmpCalendarEvent> =
        json.decodeFromJsonElement(ListSerializer(FmpCalendarEvent.serializer()), asArray(element))

    /**
     * Daily bars, oldest first. A US session ends by 21:00 UTC, so that is used as each bar's close
     * time: a bar for today's still-trading session is therefore excluded from analysis.
     */
    fun candles(element: JsonElement): List<Candle> =
        json.decodeFromJsonElement(ListSerializer(FmpEodBar.serializer()), asArray(element, historicalKey = "historical"))
            .mapNotNull { bar ->
                val day = runCatching { LocalDate.parse(bar.date.take(10)) }.getOrNull() ?: return@mapNotNull null
                val close = bar.close ?: return@mapNotNull null
                val open = bar.open ?: close
                Candle(
                    openTime = day.atTime(13, 30).toInstant(ZoneOffset.UTC).toEpochMilli(),
                    open = open,
                    high = bar.high ?: maxOf(open, close),
                    low = bar.low ?: minOf(open, close),
                    close = close,
                    volume = bar.volume ?: 0.0,
                    closeTime = day.atTime(21, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
                )
            }
            .sortedBy { it.openTime }
}

// Universe selection and Shariah business-activity screen (pure, unit-tested)

object UsStockUniverse {
    const val TOP_N = 200
    private val US_EXCHANGES = setOf("NYSE", "NASDAQ", "AMEX", "NYSE AMERICAN", "NYSEARCA")

    /**
     * Largest [n] operating companies by market cap that are not confirmed non-Shariah: no ETFs or
     * funds, no companies failing the business-activity screen, one share class per company.
     */
    fun select(rows: List<FmpScreenerRow>, n: Int = TOP_N): List<FmpScreenerRow> = rows
        .asSequence()
        .filter { it.isEtf != true && it.isFund != true && it.isActivelyTrading != false }
        .filter { (it.marketCap ?: 0.0) > 0.0 && (it.price ?: 0.0) > 0.0 }
        .filter { ShariahBusinessScreen.classify(it.sector, it.industry).first != ShariahStatus.NON_SHARIAH }
        .filter { row ->
            val ex = (row.exchangeShortName ?: row.exchange)?.uppercase()
            ex == null || ex in US_EXCHANGES
        }
        .sortedByDescending { it.marketCap }
        .distinctBy { normalise(it.companyName ?: it.symbol) }
        .take(n)
        .toList()

    private fun normalise(name: String) = name.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")
}

/**
 * First stage of AAOIFI-style screening: the business-activity screen. Companies whose core
 * business is impermissible are marked NON_SHARIAH. Everything else stays UNVERIFIED because the
 * financial-ratio screen (debt, interest income, cash) is not performed here.
 */
object ShariahBusinessScreen {
    private val EXCLUDED = listOf(
        "bank" to "Conventional banking",
        "insurance" to "Conventional insurance",
        "mortgage" to "Interest-based mortgage finance",
        "tobacco" to "Tobacco",
        "brewer" to "Alcohol",
        "wineries" to "Alcohol",
        "distiller" to "Alcohol",
        "gambling" to "Gambling",
        "casino" to "Gambling",
    )
    const val RATIOS_PENDING = "Industry screen OK · ratios unchecked"

    fun classify(sector: String?, industry: String?): Pair<ShariahStatus, String> {
        val text = listOfNotNull(industry, sector).joinToString(" ").lowercase(Locale.US)
        val hit = EXCLUDED.firstOrNull { (keyword, _) -> keyword in text }
        return if (hit != null) {
            ShariahStatus.NON_SHARIAH to "Non-Shariah (${hit.second})"
        } else {
            ShariahStatus.UNVERIFIED to RATIOS_PENDING
        }
    }
}

// Suggestion builder

class FmpUsStockSuggestionSource @Inject constructor(
    private val api: FmpApi,
    private val clock: Clock,
) {
    val isConfigured: Boolean get() = BuildConfig.FMP_API_KEY.isNotBlank()

    /** About 203 FMP calls: screener + 2 calendars + one price history per stock. */
    suspend fun fetchSuggestions(date: LocalDate): List<DailySuggestionDto> = coroutineScope {
        check(isConfigured) { "No FMP API key configured (fmp.apiKey in local.properties)." }

        val universe = UsStockUniverse.select(
            FmpParser.screener(
                call(
                    FmpEndpoints.SCREENER,
                    mapOf(
                        "country" to "US",
                        "isEtf" to "false",
                        "isFund" to "false",
                        "isActivelyTrading" to "true",
                        "marketCapMoreThan" to SCREENER_MIN_MARKET_CAP,
                        "limit" to SCREENER_LIMIT.toString(),
                    ),
                ),
            ),
        )
        if (universe.isEmpty()) throw FmpException("FMP screener returned no US stocks.")

        // Calendars are enrichment only: a failure leaves those fields empty rather than failing the refresh.
        val window = mapOf("from" to date.toString(), "to" to date.plusDays(CALENDAR_DAYS).toString())
        val nextExDividend = nextEventBySymbol(attempt { FmpParser.events(call(FmpEndpoints.DIVIDENDS_CALENDAR, window)) }.getOrNull(), date)
        val nextEarnings = nextEventBySymbol(attempt { FmpParser.events(call(FmpEndpoints.EARNINGS_CALENDAR, window)) }.getOrNull(), date)

        val historyWindow = mapOf("from" to date.minusDays(HISTORY_DAYS).toString(), "to" to date.toString())
        val gate = Semaphore(MAX_CONCURRENT_REQUESTS)
        val results = universe.map { row ->
            async {
                gate.withPermit {
                    attempt {
                        val candles = FmpParser.candles(call(FmpEndpoints.HISTORICAL_EOD, historyWindow + ("symbol" to row.symbol)))
                        buildSuggestion(row, candles, date, nextExDividend[row.symbol], nextEarnings[row.symbol])
                    }
                }
            }
        }.awaitAll()

        val ok = results.mapNotNull { it.getOrNull() }
        // A mostly-failed run (e.g. daily call limit hit midway) must not replace a good cached list.
        if (ok.size < universe.size / 2) {
            val cause = results.firstNotNullOfOrNull { it.exceptionOrNull() }
            throw FmpException("Only ${ok.size} of ${universe.size} US stocks loaded: ${describe(cause)}")
        }
        ok
    }

    private fun buildSuggestion(
        row: FmpScreenerRow,
        candles: List<Candle>,
        date: LocalDate,
        exDividendDate: LocalDate?,
        earningsDate: LocalDate?,
    ): DailySuggestionDto {
        require(candles.isNotEmpty()) { "No price history for ${row.symbol}" }
        val lastPrice = candles.last().close
        val analysis = SetupAnalyzer.analyze(candles.filter { it.closeTime < clock.millis() }, lastPrice)
        val (shariah, basis) = ShariahBusinessScreen.classify(row.sector, row.industry)
        val annualDividend = row.lastAnnualDividend ?: 0.0
        val price = row.price ?: lastPrice

        val earningsNote = earningsDate?.let { " Next earnings: ${it.format(DISPLAY_DATE)}." }.orEmpty()
        val earningsRisk = earningsDate
            ?.let { ChronoUnit.DAYS.between(date, it) }
            ?.takeIf { it in 0..EARNINGS_WARNING_DAYS }
            ?.let { " Earnings in $it day(s): gap risk through the stop." }
            .orEmpty()

        return DailySuggestionDto(
            id = "US-${row.symbol}",
            symbol = row.symbol,
            name = row.companyName ?: row.symbol,
            assetClass = AssetClass.US_STOCK,
            shariahStatus = shariah,
            shariahBasis = basis,
            paysDividend = annualDividend > 0.0,
            dividendYieldPercent = if (annualDividend > 0.0 && price > 0.0) annualDividend / price * 100.0 else null,
            exDividendDate = exDividendDate?.toString(),
            hasAgm = null, // FMP has no AGM data: shown as "no data", not "not announced".
            agmDate = null,
            agmStatus = null,
            setupType = analysis.setupType,
            timeframe = analysis.timeframe,
            referencePrice = analysis.lastPrice,
            keySupport = analysis.keySupport,
            keyResistance = analysis.keyResistance,
            catalystNote = analysis.catalystNote + earningsNote,
            riskWarning = analysis.riskWarning + earningsRisk,
            generatedDate = date.toString(),
            dataSource = DATA_SOURCE_LABEL,
            atr = analysis.atr,
            sma20 = analysis.sma20,
            sma50 = analysis.sma50,
            avgDailyValue = analysis.avgDailyValue,
            volumeRatio = analysis.volumeRatio,
        )
    }

    private suspend fun call(url: String, params: Map<String, String>): JsonElement = try {
        api.get(url, params)
    } catch (e: HttpException) {
        throw FmpException(
            when (e.code()) {
                401, 403 -> "FMP rejected the API key, or this endpoint isn't in your plan (HTTP ${e.code()})."
                402 -> "This FMP endpoint or symbol needs a paid plan (HTTP 402)."
                429 -> "FMP call limit reached (HTTP 429)."
                else -> "FMP request failed (HTTP ${e.code()})."
            },
        )
    }

    private fun nextEventBySymbol(events: List<FmpCalendarEvent>?, today: LocalDate): Map<String, LocalDate> =
        events.orEmpty()
            .mapNotNull { e -> e.date?.let { d -> runCatching { LocalDate.parse(d.take(10)) }.getOrNull() }?.let { e.symbol to it } }
            .filter { (_, d) -> !d.isBefore(today) }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, dates) -> dates.min() }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun describe(e: Throwable?) = e?.message ?: "unknown error"

    companion object {
        const val DATA_SOURCE_LABEL = "FMP"
        private const val SCREENER_MIN_MARKET_CAP = "5000000000"
        private const val SCREENER_LIMIT = 1000
        private const val CALENDAR_DAYS = 60L
        private const val HISTORY_DAYS = 200L
        private const val EARNINGS_WARNING_DAYS = 14L
        private const val MAX_CONCURRENT_REQUESTS = 5
        private val DISPLAY_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    }
}
