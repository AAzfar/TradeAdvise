package com.tradeadvise.app.domain.trade

import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.DailySuggestion
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A stock market whose latest live data is older than it should be. */
data class StaleMarket(
    val assetClass: AssetClass,
    /** Date of the newest daily bar the app has for this market. */
    val asOf: LocalDate,
    /** Weekday sessions since [asOf] that should already be in the feed. */
    val sessionsBehind: Int,
)

/**
 * Spots a daily stock feed that stopped updating. Each market's close should be in the feed by
 * [READY_BY] local time on the same day: the feed builds at 17:30 Malaysia time for Bursa and
 * 05:30 Malaysia time (16:30 New York in winter) for the US, so this leaves time for a late run.
 *
 * Public holidays aren't known, so one missing session is not reported: a market is stale only when
 * [MIN_SESSIONS_BEHIND] or more weekday sessions are missing. Crypto and sample data are ignored.
 */
object FeedFreshness {
    const val MIN_SESSIONS_BEHIND = 2
    val READY_BY: LocalTime = LocalTime.of(19, 0)

    private val ZONES = mapOf(
        AssetClass.MY_STOCK to ZoneId.of("Asia/Kuala_Lumpur"),
        AssetClass.US_STOCK to ZoneId.of("America/New_York"),
    )

    fun staleMarkets(suggestions: List<DailySuggestion>, now: Instant): List<StaleMarket> =
        ZONES.mapNotNull { (market, zone) ->
            val asOf = suggestions
                .filter { it.assetClass == market && it.isLive }
                .mapNotNull { runCatching { LocalDate.parse(it.generatedDate) }.getOrNull() }
                .maxOrNull() ?: return@mapNotNull null
            val behind = sessionsBetween(asOf, latestExpectedSession(now, zone))
            if (behind >= MIN_SESSIONS_BEHIND) StaleMarket(market, asOf, behind) else null
        }

    /** The newest weekday whose close should be published by [now]. */
    fun latestExpectedSession(now: Instant, zone: ZoneId): LocalDate {
        val local = now.atZone(zone)
        var day = if (local.toLocalTime() >= READY_BY) local.toLocalDate() else local.toLocalDate().minusDays(1)
        while (day.isWeekend()) day = day.minusDays(1)
        return day
    }

    /** Weekdays after [from] up to and including [to]; 0 when [from] is on or after [to]. */
    fun sessionsBetween(from: LocalDate, to: LocalDate): Int {
        var n = 0
        var day = from.plusDays(1)
        while (!day.isAfter(to)) {
            if (!day.isWeekend()) n++
            day = day.plusDays(1)
        }
        return n
    }

    private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)

    /** e.g. "Bursa data is from Fri 12 Dec, 3 trading days behind." */
    fun message(stale: StaleMarket): String {
        val name = if (stale.assetClass == AssetClass.MY_STOCK) "Bursa" else "US stock"
        return "$name data is from ${DAY.format(stale.asOf)}, ${stale.sessionsBehind} trading days behind."
    }

    private fun LocalDate.isWeekend() = dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY
}
