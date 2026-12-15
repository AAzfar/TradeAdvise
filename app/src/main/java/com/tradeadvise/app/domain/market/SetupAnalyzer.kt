package com.tradeadvise.app.domain.market

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/** One OHLCV bar. Times are epoch millis (UTC). */
data class Candle(
    val openTime: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double,
    val closeTime: Long,
)

data class SetupAnalysis(
    val setupType: String,
    val timeframe: String,
    val lastPrice: Double,
    val keySupport: Double,
    val keyResistance: Double,
    /** True when price is at range highs and resistance is a projection, not a tested level. */
    val resistanceProjected: Boolean,
    val atr: Double,
    val change7dPercent: Double?,
    val volumeRatio: Double?,
    val aboveSma50: Boolean?,
    val sma20: Double,
    val sma50: Double?,
    /** Average daily traded value (close x volume) over the last 20 closed days, in the quote currency. */
    val avgDailyValue: Double,
    val catalystNote: String,
    val riskWarning: String,
)

/**
 * Derives a rule-based trade setup from daily candles. Deterministic and explainable: every number
 * on the card can be traced back to a formula here. It is a screening aid, not a signal service.
 */
object SetupAnalyzer {
    const val MIN_CANDLES = 30
    const val TIMEFRAME = "Daily"
    const val ATR_PERIOD = 14
    const val PIVOT_WING = 3
    const val LEVEL_LOOKBACK = 90
    const val BREAKOUT_LOOKBACK = 20
    const val PROJECTED_RESISTANCE_ATR = 3.0
    const val PROJECTED_SUPPORT_ATR = 2.0

    const val SETUP_BREAKOUT = "Breakout Above Resistance"
    const val SETUP_PULLBACK = "Pullback in Uptrend"
    const val SETUP_SUPPORT_BOUNCE = "Support Bounce"
    const val SETUP_RANGE = "Range: No Clear Trigger"

    /**
     * @param closed fully closed daily candles, oldest first.
     * @param lastPrice latest traded price (may come from the still-open candle).
     */
    fun analyze(closed: List<Candle>, lastPrice: Double): SetupAnalysis {
        require(closed.size >= MIN_CANDLES) { "Need at least $MIN_CANDLES closed candles, got ${closed.size}" }
        require(lastPrice > 0.0) { "lastPrice must be positive" }

        val atr = atr(closed, ATR_PERIOD)
        val sma20 = closed.takeLast(20).map { it.close }.average()
        val sma50 = if (closed.size >= 50) closed.takeLast(50).map { it.close }.average() else null
        val window = closed.takeLast(LEVEL_LOOKBACK)

        // Support: nearest swing low below price; else recent low; else projected from volatility.
        val recentLow = closed.takeLast(20).minOf { it.low }
        val support = pivotLows(window).filter { it < lastPrice }.maxOrNull()
            ?: recentLow.takeIf { it < lastPrice }
            ?: (lastPrice - PROJECTED_SUPPORT_ATR * atr)

        // Resistance: nearest swing high above price; else range high; else projected.
        val rangeHigh = window.maxOf { it.high }
        val pivotResistance = pivotHighs(window).filter { it > lastPrice }.minOrNull()
        val resistanceProjected = pivotResistance == null && rangeHigh <= lastPrice
        val resistance = pivotResistance
            ?: rangeHigh.takeIf { it > lastPrice }
            ?: (lastPrice + PROJECTED_RESISTANCE_ATR * atr)

        // Setup classification, in priority order.
        val lastClosed = closed.last()
        val priorHigh = closed.dropLast(1).takeLast(BREAKOUT_LOOKBACK).maxOf { it.high }
        val tenDayHigh = closed.takeLast(10).maxOf { it.high }
        val (setupType, keySupport) = when {
            lastClosed.close > priorHigh && lastPrice > priorHigh ->
                // Broken resistance becomes the retest level.
                SETUP_BREAKOUT to max(support, priorHigh).coerceAtMost(lastPrice)
            sma50 != null && lastPrice > sma50 && abs(lastPrice - sma20) <= atr && lastPrice < tenDayHigh ->
                SETUP_PULLBACK to support
            lastPrice - support <= 1.5 * atr && lastClosed.close > lastClosed.open ->
                SETUP_SUPPORT_BOUNCE to support
            else -> SETUP_RANGE to support
        }

        val change7d = if (closed.size >= 7) (lastPrice / closed[closed.size - 7].close - 1.0) * 100.0 else null
        val priorVolumes = closed.dropLast(1).takeLast(20).map { it.volume }
        val volumeRatio = priorVolumes.average().takeIf { it > 0.0 }?.let { lastClosed.volume / it }
        val aboveSma50 = sma50?.let { lastPrice > it }
        val avgDailyValue = closed.takeLast(20).map { it.close * it.volume }.average()

        return SetupAnalysis(
            setupType = setupType,
            timeframe = TIMEFRAME,
            lastPrice = lastPrice,
            keySupport = keySupport,
            keyResistance = resistance,
            resistanceProjected = resistanceProjected,
            atr = atr,
            change7dPercent = change7d,
            volumeRatio = volumeRatio,
            aboveSma50 = aboveSma50,
            sma20 = sma20,
            sma50 = sma50,
            avgDailyValue = avgDailyValue,
            catalystNote = catalystNote(change7d, volumeRatio, aboveSma50),
            riskWarning = riskWarning(lastPrice, keySupport, atr, resistanceProjected),
        )
    }

    /** Wilder-style average true range (simple mean of the last [period] true ranges). */
    fun atr(candles: List<Candle>, period: Int): Double {
        val trs = candles.zipWithNext { prev, cur ->
            maxOf(cur.high - cur.low, abs(cur.high - prev.close), abs(cur.low - prev.close))
        }
        return trs.takeLast(period).average()
    }

    fun pivotLows(c: List<Candle>, wing: Int = PIVOT_WING): List<Double> =
        (wing until c.size - wing).filter { i -> (i - wing..i + wing).all { c[it].low >= c[i].low } }.map { c[it].low }

    fun pivotHighs(c: List<Candle>, wing: Int = PIVOT_WING): List<Double> =
        (wing until c.size - wing).filter { i -> (i - wing..i + wing).all { c[it].high <= c[i].high } }.map { c[it].high }

    private fun catalystNote(change7d: Double?, volumeRatio: Double?, aboveSma50: Boolean?): String {
        val parts = buildList {
            change7d?.let { add("7-day change ${signed(it)}%") }
            volumeRatio?.let { add("yesterday's volume ${fmt(it, 1)}× its 20-day average") }
            aboveSma50?.let { add(if (it) "price above the 50-day average" else "price below the 50-day average") }
        }
        return if (parts.isEmpty()) "Auto-generated from daily candles." else parts.joinToString(", ").replaceFirstChar { it.uppercase() } + "."
    }

    private fun riskWarning(price: Double, support: Double, atr: Double, resistanceProjected: Boolean): String {
        val atrPct = atr / price * 100.0
        return buildString {
            append("Daily range (ATR $ATR_PERIOD) is ${fmt(atrPct, 1)}% of price. Size from the full stop distance.")
            if (price - support > 2.5 * atr) append(" Support is far below, so a stop there is wide.")
            if (resistanceProjected) append(" At range highs: resistance is projected (${PROJECTED_RESISTANCE_ATR.toInt()} × ATR), not tested.")
        }
    }

    private fun signed(v: Double) = (if (v >= 0) "+" else "") + fmt(v, 1)
    private fun fmt(v: Double, d: Int) = String.format(Locale.US, "%.${d}f", v)
}
