package com.tradeadvise.app.domain

import com.tradeadvise.app.data.remote.crypto.BinanceKlineParser
import com.tradeadvise.app.domain.market.Candle
import com.tradeadvise.app.domain.market.SetupAnalyzer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupAnalyzerTest {

    private val day = 86_400_000L

    /** Builds daily candles from closes with a fixed +/- range around each close. */
    private fun candles(closes: List<Double>, range: Double = 1.0, volume: (Int) -> Double = { 100.0 }) =
        closes.mapIndexed { i, c ->
            val open = if (i == 0) c else closes[i - 1]
            Candle(i * day, open, maxOf(open, c) + range, minOf(open, c) - range, c, volume(i), (i + 1) * day - 1)
        }

    @Test fun parsesBinanceKlinesWithStringPrices() {
        val raw = """[[1796860800000,"50431.94","50434.99","46693.00","46920.25","32143.04",1796947199999,"1549117347.8",6104233,"14854.7","715487031.1","0"]]"""
        val rows = Json.decodeFromString<List<JsonArray>>(raw)
        val c = BinanceKlineParser.parse(rows).single()
        assertEquals(1796860800000L, c.openTime)
        assertEquals(50434.99, c.high, 1e-9)
        assertEquals(46693.00, c.low, 1e-9)
        assertEquals(46920.25, c.close, 1e-9)
        assertEquals(1796947199999L, c.closeTime)
    }

    @Test fun detectsBreakoutAndUsesBrokenLevelAsSupport() {
        // 40 days ranging 100-105, then a close at 110 above the 20-day high (~106).
        val closes = List(40) { if (it % 2 == 0) 100.0 else 105.0 } + 110.0
        val a = SetupAnalyzer.analyze(candles(closes), lastPrice = 110.5)
        assertEquals(SetupAnalyzer.SETUP_BREAKOUT, a.setupType)
        assertTrue("support ${a.keySupport} should be at/under price", a.keySupport <= 110.5)
        assertTrue("support ${a.keySupport} should be the broken range high", a.keySupport >= 105.0)
        assertTrue(a.keyResistance > 110.5)
    }

    @Test fun projectsResistanceAtAllTimeHighs() {
        val closes = List(60) { 100.0 + it } // steady uptrend, price always at highs
        val a = SetupAnalyzer.analyze(candles(closes), lastPrice = 170.0)
        assertTrue(a.resistanceProjected)
        assertEquals(170.0 + SetupAnalyzer.PROJECTED_RESISTANCE_ATR * a.atr, a.keyResistance, 1e-9)
        assertTrue(a.riskWarning.contains("projected"))
    }

    @Test fun supportIsAlwaysBelowAndResistanceAboveLastPrice() {
        val closes = List(80) { 100.0 + 10 * kotlin.math.sin(it / 5.0) }
        val price = closes.last()
        val a = SetupAnalyzer.analyze(candles(closes), lastPrice = price)
        assertTrue("support ${a.keySupport} < $price", a.keySupport < price)
        assertTrue("resistance ${a.keyResistance} > $price", a.keyResistance > price)
    }

    @Test fun atrIsMeanTrueRange() {
        // Flat closes at 100 with +/-1 range: every true range is 2.
        val a = SetupAnalyzer.atr(candles(List(30) { 100.0 }), 14)
        assertEquals(2.0, a, 1e-9)
    }

    @Test fun catalystNoteReportsVolumeRatio() {
        val closes = List(40) { if (it % 2 == 0) 100.0 else 102.0 }
        val a = SetupAnalyzer.analyze(candles(closes, volume = { if (it == 39) 300.0 else 100.0 }), lastPrice = 102.0)
        assertEquals(3.0, a.volumeRatio!!, 1e-9)
        assertTrue(a.catalystNote, a.catalystNote.contains("3.0×"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTooFewCandles() {
        SetupAnalyzer.analyze(candles(List(10) { 100.0 }), 100.0)
    }
}
