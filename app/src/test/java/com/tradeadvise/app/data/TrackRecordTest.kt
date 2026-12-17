package com.tradeadvise.app.data

import com.tradeadvise.app.data.remote.stocks.TrackRecordDto
import com.tradeadvise.app.data.remote.stocks.TrackRecordParser
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.trade.TrackRecordText
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TrackRecordTest {

    /** Same configuration as AppModule.provideJson. */
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    /** Shape written by pipeline/evaluate_ranking.py --track-record. */
    private fun file(
        avgR: Double = -0.019,
        stop: Double = 0.5,
        schema: Int = 1,
        trades: Int = 995,
        vbRule: String = ""","volumeBreakout":{"stopAtr":1.0,"targetR":3.0,"holdDays":20}""",
        vbStats: String = "null",
    ) = """
        {"schemaVersion":$schema,"generatedAt":"2026-12-19T10:00:00+08:00","source":"backtest",
         "rule":{"stopBufferAtr":$stop,"minRiskReward":1.5,"breakoutPenalty":2.0$vbRule},
         "from":"2025-12-02","to":"2026-11-18","tradingDays":250,"horizonDays":10,
         "buySetups":{"trades":$trades,"avgR":$avgR,"totalR":-19.0,"winRatePercent":33.8,"targetHitPercent":25.3,"stoppedPercent":63.8},
         "byMarket":{"MY_STOCK":{"trades":373,"avgR":-0.044,"totalR":-16.3,"winRatePercent":33.0,"targetHitPercent":22.3,"stoppedPercent":63.3},
                     "US_STOCK":{"trades":622,"avgR":-0.004,"totalR":-2.7,"winRatePercent":34.2,"targetHitPercent":27.2,"stoppedPercent":64.1},
                     "SOMETHING_NEW":{"trades":1,"avgR":1.0}},
         "volumeBreakouts":$vbStats,
         "includesCosts":false}
    """.trimIndent()

    private fun parse(s: String) = TrackRecordParser.toDomain(json.decodeFromString(TrackRecordDto.serializer(), s))

    @Test
    fun parsesThePipelineFile() {
        val tr = parse(file())
        assertNotNull(tr)
        tr!!
        assertEquals(995, tr.buySetups.trades)
        assertEquals(LocalDate.of(2025, 12, 2), tr.from)
        assertEquals(setOf(AssetClass.MY_STOCK, AssetClass.US_STOCK), tr.byMarket.keys) // unknown markets dropped
        assertFalse(tr.isPositive)
        assertTrue(tr.matchesAppRule)
    }

    @Test
    fun unknownSchemaOrNoTradesShowsNothing() {
        assertNull(parse(file(schema = 2)))
        assertNull(parse(file(trades = 0)))
        assertNull(parse("""{"schemaVersion":1,"buySetups":null}"""))
    }

    @Test
    fun textSaysWhatHappenedAndItsLimits() {
        val tr = parse(file())!!
        assertEquals(
            "Buy setups have averaged −0.02R per trade over the past year (backtest, 995 trades).",
            TrackRecordText.headline(tr),
        )
        assertEquals(
            "Dec 2025 – Nov 2026 · 25% hit target, 64% stopped · Bursa −0.04R, US 0.00R · Before trading costs; not a forecast.",
            TrackRecordText.detail(tr),
        )
        assertEquals("+0.09R", TrackRecordText.r(0.09))
        assertTrue(parse(file(avgR = 0.09))!!.isPositive)
    }

    @Test
    fun flagsAResultTestedWithAnotherRule() {
        val tr = parse(file(stop = 0.25))!!
        assertFalse(tr.matchesAppRule)
        assertTrue(TrackRecordText.detail(tr).contains("Tested with an older rule"))
        // A file from before volume breakouts existed was tested without them.
        assertFalse(parse(file(vbRule = ""))!!.matchesAppRule)
    }

    @Test
    fun showsVolumeBreakoutResults() {
        val tr = parse(file(vbStats = """{"trades":120,"avgR":0.113,"totalR":13.6,"winRatePercent":39.0,"targetHitPercent":20.0,"stoppedPercent":55.0}"""))!!
        assertEquals(120, tr.volumeBreakouts!!.trades)
        assertTrue(TrackRecordText.detail(tr).contains(" · Volume breakouts +0.11R (120) · "))
        assertNull(parse(file(vbStats = """{"trades":0,"avgR":0.0}"""))!!.volumeBreakouts)
    }

    @Test
    fun urlComesFromSettingOrSitsNextToTheFeed() {
        val feed = "https://raw.githubusercontent.com/me/repo/feed/daily_suggestions.json"
        assertEquals("https://raw.githubusercontent.com/me/repo/history/track_record.json", TrackRecordParser.resolveUrl("", feed))
        assertEquals("https://x/tr.json", TrackRecordParser.resolveUrl(" https://x/tr.json ", feed))
        assertEquals("", TrackRecordParser.resolveUrl("", "https://example.com/other.json"))
        assertEquals("", TrackRecordParser.resolveUrl("", ""))
    }
}
