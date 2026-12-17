package com.tradeadvise.app.domain.market

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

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
    /** Wilder's ADX (14); null with under 28 candles. */
    val adx: Double?,
    /** Yesterday's Bollinger bandwidth was in the lowest fifth of 120 days; null with under 140 candles. */
    val bollingerSqueeze: Boolean?,
    val catalystNote: String,
    val riskWarning: String,
)

/**
 * Derives a rule-based trade setup from daily candles. Deterministic and explainable: every number
 * on the card can be traced back to a formula here. It is a screening aid, not a signal service.
 *
 * Volume breakout: a close above the 20-day high on at least 1.5× average volume, in a trending
 * market (ADX above 25) or out of a Bollinger squeeze. Its plan is fixed by the rule: stop 1 × ATR
 * under the broken level, target 3R, sell after 20 trading days if neither is hit. Backtested on
 * Jan 2022 - Nov 2025 at about +0.10R a trade before costs (README, "Volume breakouts"). For it,
 * keySupport is the broken level and keyResistance the 3R target.
 *
 * pipeline/stockfeed/setup_analyzer.py is a line-for-line port: change both together.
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
    const val SETUP_VOLUME_BREAKOUT = "Volume Breakout"

    const val VOLUME_SURGE_RATIO = 1.5
    const val ADX_PERIOD = 14
    const val ADX_TRENDING = 25.0
    const val BANDWIDTH_PERIOD = 20
    const val SQUEEZE_LOOKBACK = 120
    const val VOLUME_BREAKOUT_MIN_CANDLES = BANDWIDTH_PERIOD + SQUEEZE_LOOKBACK
    const val VOLUME_BREAKOUT_STOP_ATR = 1.0
    const val VOLUME_BREAKOUT_TARGET_R = 3.0
    const val VOLUME_BREAKOUT_HOLD_DAYS = 20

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
        var resistanceProjected = pivotResistance == null && rangeHigh <= lastPrice
        var resistance = pivotResistance
            ?: rangeHigh.takeIf { it > lastPrice }
            ?: (lastPrice + PROJECTED_RESISTANCE_ATR * atr)

        val lastClosed = closed.last()
        val priorVolumes = closed.dropLast(1).takeLast(20).map { it.volume }
        val volumeRatio = priorVolumes.average().takeIf { it > 0.0 }?.let { lastClosed.volume / it }
        val adx = adx(closed)
        val squeeze = bollingerSqueeze(closed)

        // Setup classification, in priority order.
        val priorHigh = closed.dropLast(1).takeLast(BREAKOUT_LOOKBACK).maxOf { it.high }
        val tenDayHigh = closed.takeLast(10).maxOf { it.high }
        val breakout = lastClosed.close > priorHigh && lastPrice > priorHigh
        val volumeBreakout = breakout &&
            closed.size >= VOLUME_BREAKOUT_MIN_CANDLES &&
            volumeRatio != null && volumeRatio >= VOLUME_SURGE_RATIO &&
            ((adx != null && adx > ADX_TRENDING) || squeeze == true)
        if (volumeBreakout) {
            val stop = priorHigh - VOLUME_BREAKOUT_STOP_ATR * atr
            resistance = lastPrice + VOLUME_BREAKOUT_TARGET_R * (lastPrice - stop)
            resistanceProjected = false
        }
        val (setupType, keySupport) = when {
            volumeBreakout -> SETUP_VOLUME_BREAKOUT to priorHigh
            breakout ->
                // Broken resistance becomes the retest level.
                SETUP_BREAKOUT to max(support, priorHigh).coerceAtMost(lastPrice)
            sma50 != null && lastPrice > sma50 && abs(lastPrice - sma20) <= atr && lastPrice < tenDayHigh ->
                SETUP_PULLBACK to support
            lastPrice - support <= 1.5 * atr && lastClosed.close > lastClosed.open ->
                SETUP_SUPPORT_BOUNCE to support
            else -> SETUP_RANGE to support
        }

        val change7d = if (closed.size >= 7) (lastPrice / closed[closed.size - 7].close - 1.0) * 100.0 else null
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
            adx = adx,
            bollingerSqueeze = squeeze,
            catalystNote = catalystNote(
                change7d, volumeRatio, aboveSma50,
                breakoutAdx = adx.takeIf { volumeBreakout },
                breakoutSqueeze = squeeze.takeIf { volumeBreakout },
            ),
            riskWarning = riskWarning(lastPrice, keySupport, atr, resistanceProjected, volumeBreakout),
        )
    }

    /** Wilder-style average true range (simple mean of the last [period] true ranges). */
    fun atr(candles: List<Candle>, period: Int): Double {
        val trs = candles.zipWithNext { prev, cur ->
            maxOf(cur.high - cur.low, abs(cur.high - prev.close), abs(cur.low - prev.close))
        }
        return trs.takeLast(period).average()
    }

    /** Wilder smoothing: the first value is the mean of [period] values, then s = (s × (period − 1) + v) / period. */
    private fun wilder(values: List<Double>, period: Int): List<Double?> {
        var s: Double? = null
        return values.indices.map { i ->
            if (i + 1 < period) return@map null
            val prev = s
            val next = if (prev == null) values.subList(i + 1 - period, i + 1).average() else (prev * (period - 1) + values[i]) / period
            s = next
            next
        }
    }

    /** Wilder's average directional index of the last candle; null without 2 × [period] candles. */
    fun adx(c: List<Candle>, period: Int = ADX_PERIOD): Double? {
        if (c.size < 2 * period) return null
        val tr = mutableListOf(c[0].high - c[0].low)
        val plusDm = mutableListOf(0.0)
        val minusDm = mutableListOf(0.0)
        for (i in 1 until c.size) {
            val prev = c[i - 1]
            val cur = c[i]
            tr += maxOf(cur.high - cur.low, abs(cur.high - prev.close), abs(cur.low - prev.close))
            val up = cur.high - prev.high
            val down = prev.low - cur.low
            plusDm += if (up > down && up > 0.0) up else 0.0
            minusDm += if (down > up && down > 0.0) down else 0.0
        }
        val atrS = wilder(tr, period)
        val plusS = wilder(plusDm, period)
        val minusS = wilder(minusDm, period)
        val dx = (period - 1 until c.size).map { i ->
            val a = atrS[i]!!
            val pdi = if (a != 0.0) 100.0 * plusS[i]!! / a else 0.0
            val mdi = if (a != 0.0) 100.0 * minusS[i]!! / a else 0.0
            if (pdi + mdi == 0.0) 0.0 else 100.0 * abs(pdi - mdi) / (pdi + mdi)
        }
        return wilder(dx, period).last()
    }

    /** Bollinger bandwidth of 20-day bands at 2 standard deviations: (upper − lower) / middle. */
    fun bandwidth(closes: List<Double>): Double {
        val m = closes.average()
        val sd = sqrt(closes.sumOf { (it - m) * (it - m) } / closes.size)
        return if (m != 0.0) 4.0 * sd / m else 0.0
    }

    /** True when yesterday's bandwidth was in the lowest fifth of the last [SQUEEZE_LOOKBACK] days. */
    fun bollingerSqueeze(c: List<Candle>): Boolean? {
        if (c.size < VOLUME_BREAKOUT_MIN_CANDLES) return null
        val closes = c.map { it.close }
        val k = closes.size - 1
        val widths = (k - SQUEEZE_LOOKBACK until k).map { i -> bandwidth(closes.subList(i - BANDWIDTH_PERIOD + 1, i + 1)) }
        return widths.last() <= widths.sorted()[widths.size / 5]
    }

    fun pivotLows(c: List<Candle>, wing: Int = PIVOT_WING): List<Double> =
        (wing until c.size - wing).filter { i -> (i - wing..i + wing).all { c[it].low >= c[i].low } }.map { c[it].low }

    fun pivotHighs(c: List<Candle>, wing: Int = PIVOT_WING): List<Double> =
        (wing until c.size - wing).filter { i -> (i - wing..i + wing).all { c[it].high <= c[i].high } }.map { c[it].high }

    private fun catalystNote(
        change7d: Double?,
        volumeRatio: Double?,
        aboveSma50: Boolean?,
        breakoutAdx: Double? = null,
        breakoutSqueeze: Boolean? = null,
    ): String {
        val parts = buildList {
            change7d?.let { add("7-day change ${signed(it)}%") }
            volumeRatio?.let { add("yesterday's volume ${fmt(it, 1)}× its 20-day average") }
            aboveSma50?.let { add(if (it) "price above the 50-day average" else "price below the 50-day average") }
            breakoutAdx?.takeIf { it > ADX_TRENDING }?.let { add("trending (ADX ${fmt(it, 0)})") }
            if (breakoutSqueeze == true) add("breaking out of a Bollinger squeeze")
        }
        return if (parts.isEmpty()) "Auto-generated from daily candles." else parts.joinToString(", ").replaceFirstChar { it.uppercase() } + "."
    }

    private fun riskWarning(price: Double, support: Double, atr: Double, resistanceProjected: Boolean, volumeBreakout: Boolean): String {
        val atrPct = atr / price * 100.0
        return buildString {
            append("Daily range (ATR $ATR_PERIOD) is ${fmt(atrPct, 1)}% of price. Size from the full stop distance.")
            if (volumeBreakout) {
                append(
                    " Volume breakout plan: stop ${g(VOLUME_BREAKOUT_STOP_ATR)} × ATR under the broken level, target " +
                        "${g(VOLUME_BREAKOUT_TARGET_R)}R; sell at the close after $VOLUME_BREAKOUT_HOLD_DAYS trading days if neither is hit.",
                )
                return@buildString
            }
            if (price - support > 2.5 * atr) append(" Support is far below, so a stop there is wide.")
            if (resistanceProjected) append(" At range highs: resistance is projected (${PROJECTED_RESISTANCE_ATR.toInt()} × ATR), not tested.")
        }
    }

    /** Like Python's :g for these constants: 1.0 → "1", 1.5 → "1.5". */
    private fun g(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else v.toString()
    private fun signed(v: Double) = (if (v >= 0) "+" else "") + fmt(v, 1)
    private fun fmt(v: Double, d: Int) = String.format(Locale.US, "%.${d}f", v)
}
