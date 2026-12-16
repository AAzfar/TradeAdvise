package com.tradeadvise.app.domain

import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.DailySuggestion
import com.tradeadvise.app.domain.model.ShariahStatus
import com.tradeadvise.app.domain.trade.FeedFreshness
import com.tradeadvise.app.domain.trade.StaleMarket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class FeedFreshnessTest {

    private val myt = ZoneId.of("Asia/Kuala_Lumpur")
    private val ny = ZoneId.of("America/New_York")

    /** A time in Malaysia, as an instant. */
    private fun myt(iso: String): Instant = java.time.LocalDateTime.parse(iso).atZone(myt).toInstant()

    private fun row(market: AssetClass, date: String, live: Boolean = true) = DailySuggestion(
        id = "$market-$date-$live", symbol = "X", name = "X", assetClass = market,
        shariahStatus = ShariahStatus.SHARIAH_COMPLIANT, shariahBasis = "", paysDividend = null,
        dividendYieldPercent = null, exDividendDate = null, hasAgm = null, agmDate = null, agmStatus = null,
        setupType = "Pullback", timeframe = "Daily", referencePrice = 10.0, keySupport = 9.8, keyResistance = 11.0,
        catalystNote = "", riskWarning = "", generatedDate = date, fetchedAt = 0L,
        dataSource = if (live) "Yahoo (daily batch)" else null,
    )

    @Test fun expectedSessionWaitsForTheEveningBuild() {
        // Wed 16 Dec 2026: Bursa's close is expected from 19:00 Malaysia time.
        assertEquals(LocalDate.of(2026, 12, 15), FeedFreshness.latestExpectedSession(myt("2026-12-16T18:59"), myt))
        assertEquals(LocalDate.of(2026, 12, 16), FeedFreshness.latestExpectedSession(myt("2026-12-16T19:00"), myt))
        // Monday morning: Friday's close.
        assertEquals(LocalDate.of(2026, 12, 11), FeedFreshness.latestExpectedSession(myt("2026-12-14T09:00"), myt))
        // US: Tue 15 Dec's close is expected from 19:00 New York = 08:00 Wed in Malaysia.
        assertEquals(LocalDate.of(2026, 12, 14), FeedFreshness.latestExpectedSession(myt("2026-12-16T07:59"), ny))
        assertEquals(LocalDate.of(2026, 12, 15), FeedFreshness.latestExpectedSession(myt("2026-12-16T08:00"), ny))
    }

    @Test fun countsWeekdaysOnly() {
        assertEquals(0, FeedFreshness.sessionsBetween(LocalDate.of(2026, 12, 11), LocalDate.of(2026, 12, 11)))
        assertEquals(1, FeedFreshness.sessionsBetween(LocalDate.of(2026, 12, 11), LocalDate.of(2026, 12, 14))) // Fri → Mon
        assertEquals(0, FeedFreshness.sessionsBetween(LocalDate.of(2026, 12, 16), LocalDate.of(2026, 12, 15)))
    }

    @Test fun oneMissingSessionIsToleratedTwoAreReported() {
        val now = myt("2026-12-16T20:00") // Bursa expects Wed 16, US expects Tue 15
        val fresh = listOf(row(AssetClass.MY_STOCK, "2026-12-15"), row(AssetClass.US_STOCK, "2026-12-15"))
        assertTrue(FeedFreshness.staleMarkets(fresh, now).isEmpty())

        val old = listOf(
            row(AssetClass.MY_STOCK, "2026-12-11"), row(AssetClass.MY_STOCK, "2026-12-14"), // newest counts
            row(AssetClass.US_STOCK, "2026-12-11"),
            row(AssetClass.CRYPTO, "2026-12-01"),
        )
        assertEquals(
            listOf(
                StaleMarket(AssetClass.MY_STOCK, LocalDate.of(2026, 12, 14), 2),
                StaleMarket(AssetClass.US_STOCK, LocalDate.of(2026, 12, 11), 2),
            ),
            FeedFreshness.staleMarkets(old, now),
        )
    }

    @Test fun sampleDataIsIgnored() {
        assertTrue(FeedFreshness.staleMarkets(listOf(row(AssetClass.MY_STOCK, "2025-01-01", live = false)), myt("2026-12-16T20:00")).isEmpty())
    }

    @Test fun message() {
        assertEquals(
            "Bursa data is from Fri 11 Dec, 3 trading days behind.",
            FeedFreshness.message(StaleMarket(AssetClass.MY_STOCK, LocalDate.of(2026, 12, 11), 3)),
        )
    }
}
