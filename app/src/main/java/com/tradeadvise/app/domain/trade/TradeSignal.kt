package com.tradeadvise.app.domain.trade

import com.tradeadvise.app.domain.market.SetupAnalyzer
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.ShariahStatus
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

enum class SignalAction(val label: String) {
    BUY_SETUP("Buy setup"),
    WAIT("Wait"),
    AVOID("Avoid"),
}

/**
 * A rule-based long-only plan for one asset. It suggests levels; it never approves a trade. The
 * user still applies it, adjusts it and passes the checklist gate.
 */
data class TradeSignal(
    val action: SignalAction,
    val headline: String,
    /** Suggested entry: the last price for a buy setup, the better entry for a wait. */
    val entry: Double?,
    val stopLoss: Double?,
    val takeProfit: Double?,
    val riskReward: Double?,
    val reasons: List<String>,
    /** Trading days to hold before selling at the close if neither level is hit; null = no time exit. */
    val holdDays: Int? = null,
)

object TradeSignalEngine {
    /** Stop goes this many ATRs under support, so a wick through the level doesn't stop the trade out. */
    const val STOP_BUFFER_ATR = 0.5

    /** A stop further than this from entry needs a better entry first. */
    const val MAX_STOP_DISTANCE_ATR = 3.0

    /** ATRs between the stop and key support: a volume breakout's stop sits 1 ATR under the broken level. */
    fun stopBufferAtr(setupType: String?): Double =
        if (setupType == SetupAnalyzer.SETUP_VOLUME_BREAKOUT) SetupAnalyzer.VOLUME_BREAKOUT_STOP_ATR else STOP_BUFFER_ATR

    fun suggest(m: MarketContext): TradeSignal? {
        if (m.shariahStatus == ShariahStatus.NON_SHARIAH) {
            return TradeSignal(SignalAction.AVOID, "Not Shariah-compliant", null, null, null, null, listOfNotNull(m.shariahBasis))
        }
        val price = m.lastPrice ?: return null
        val support = m.keySupport ?: return null
        val resistance = m.keyResistance ?: return null
        val atr = m.atr?.takeIf { it > 0.0 } ?: return null
        val ac = m.assetClass

        val volumeBreakout = m.setupType == SetupAnalyzer.SETUP_VOLUME_BREAKOUT
        val buffer = stopBufferAtr(m.setupType)
        val stop = PriceTicks.roundDown(support - buffer * atr, ac).takeIf { it > 0.0 } ?: return null
        val entry = PriceTicks.roundNearest(price, ac)
        val target = PriceTicks.roundDown(resistance, ac)
        val minRr = PositionSizingCalculator.MIN_RISK_REWARD
        // Entry at which the target at resistance gives exactly the minimum R:R.
        val betterEntry = PriceTicks.roundDown((target + minRr * stop) / (1.0 + minRr), ac).takeIf { it > stop }

        val risk = entry - stop
        val rr = if (risk > 0.0) (target - entry) / risk else null
        val reasons = mutableListOf<String>()
        reasons += "Support ${AutoChecklist.num(support)}, resistance ${AutoChecklist.num(resistance)}, " +
            "daily range (ATR) ${AutoChecklist.num(atr)}."
        reasons += if (volumeBreakout) {
            "Stop ${AutoChecklist.num(stop)} = broken level − ${dec(buffer)} × ATR; target = ${dec(SetupAnalyzer.VOLUME_BREAKOUT_TARGET_R)}R from entry."
        } else {
            "Stop ${AutoChecklist.num(stop)} = support − $buffer × ATR."
        }

        val trendKnown = m.sma50 != null && m.sma20 != null
        val trendUp = trendKnown && price > m.sma50!! && m.sma20!! > m.sma50
        if (trendKnown) {
            reasons += if (trendUp) "Uptrend: price and the 20-day average are above the 50-day." else "No uptrend: price or the 20-day average is below the 50-day."
        }

        fun wait(headline: String, why: String): TradeSignal {
            reasons.add(0, why)
            // A wait plan never buys above the market: if price already offers the minimum R:R, plan from price.
            val planEntry = when {
                betterEntry == null -> null
                risk > 0.0 && betterEntry >= entry -> entry
                else -> betterEntry
            }
            if (planEntry != null && planEntry < entry) {
                reasons += "A 1:${dec(minRr)} entry to resistance is at or below ${AutoChecklist.num(planEntry)}."
            } else if (planEntry != null) {
                reasons += "Levels from the current price give 1:${dec((target - planEntry) / (planEntry - stop))}, once the trigger appears."
            }
            return TradeSignal(
                action = SignalAction.WAIT,
                headline = headline,
                entry = planEntry,
                stopLoss = stop,
                takeProfit = target,
                riskReward = planEntry?.let { (target - it) / (it - stop) },
                reasons = reasons,
            )
        }

        if (volumeBreakout && risk > 0.0 && rr != null && rr + 1e-9 >= minRr) {
            // The tested rule: no trend filter or stop cap (ADX or a squeeze stands in for them).
            reasons.add(0, "Volume breakout with 1:${dec(rr)} reward: a close above the 20-day high on heavy volume.")
            reasons += "Time exit: sell at the close after ${SetupAnalyzer.VOLUME_BREAKOUT_HOLD_DAYS} trading days if neither level is hit. " +
                "That is how the rule was tested."
            return TradeSignal(
                SignalAction.BUY_SETUP, SetupAnalyzer.SETUP_VOLUME_BREAKOUT, entry, stop, target, rr, reasons,
                holdDays = SetupAnalyzer.VOLUME_BREAKOUT_HOLD_DAYS,
            )
        }

        return when {
            risk <= 0.0 -> wait("Below support", "Price is at or under the stop level: wait for a close back above support.")
            m.setupType == SetupAnalyzer.SETUP_RANGE ->
                wait("No trigger today", "Range with no trigger: watch for a close above ${AutoChecklist.num(resistance)} or a bounce at support.")
            trendKnown && !trendUp -> wait("Trend not aligned", "Long setups against the daily trend fail more often.")
            risk > MAX_STOP_DISTANCE_ATR * atr ->
                wait("Stop too far", "The stop would be ${dec(risk / atr)} ATR away: wait for price nearer support.")
            rr == null || rr + 1e-9 < minRr ->
                wait("Reward too small", "Resistance caps the reward at 1:${dec(rr ?: 0.0)} from here (minimum 1:${dec(minRr)}).")
            else -> {
                reasons.add(0, "${m.setupType ?: "Setup"} with 1:${dec(rr)} reward to resistance.")
                TradeSignal(SignalAction.BUY_SETUP, m.setupType ?: "Buy setup", entry, stop, target, rr, reasons)
            }
        }
    }

    /**
     * The date [days] trading days after [from]. Stocks count weekdays (exchange holidays aren't known, so
     * it can be a day or two early); crypto trades every day, so it counts calendar days.
     */
    fun timeExitDate(from: LocalDate, days: Int, assetClass: AssetClass): LocalDate {
        if (assetClass == AssetClass.CRYPTO) return from.plusDays(days.toLong())
        var d = from
        var left = days
        while (left > 0) {
            d = d.plusDays(1)
            if (d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY) left--
        }
        return d
    }

    /** The plan note for a time exit, e.g. "Time exit: sell at the close on Wed 13 Jan 2027 (20 trading days) …". */
    fun timeExitNote(from: LocalDate, days: Int, assetClass: AssetClass): String {
        val span = if (assetClass == AssetClass.CRYPTO) "$days days; the daily close is 00:00 UTC" else "$days trading days"
        return "Time exit: sell at the close on ${NOTE_DATE.format(timeExitDate(from, days, assetClass))} ($span) " +
            "if neither the stop nor the target is hit."
    }

    private val NOTE_DATE = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.UK)

    private fun dec(v: Double) = String.format(Locale.US, "%.2f", v)
}

/** Rounds prices to valid tick sizes, so a suggested plan can be entered as-is. */
object PriceTicks {
    /** Bursa Malaysia tick sizes for stocks. */
    fun tick(price: Double, assetClass: AssetClass): BigDecimal = when (assetClass) {
        AssetClass.MY_STOCK -> when {
            price < 1.0 -> BigDecimal("0.005")
            price < 10.0 -> BigDecimal("0.01")
            price < 100.0 -> BigDecimal("0.02")
            else -> BigDecimal("0.10")
        }
        AssetClass.US_STOCK -> if (price < 1.0) BigDecimal("0.0001") else BigDecimal("0.01")
        // Crypto: five significant figures.
        AssetClass.CRYPTO -> BigDecimal.valueOf(10.0.pow(floor(log10(price.coerceAtLeast(1e-12))) - 4))
    }

    fun roundDown(price: Double, assetClass: AssetClass): Double = round(price, assetClass, RoundingMode.FLOOR)
    fun roundNearest(price: Double, assetClass: AssetClass): Double = round(price, assetClass, RoundingMode.HALF_UP)

    private fun round(price: Double, assetClass: AssetClass, mode: RoundingMode): Double {
        if (price <= 0.0) return price
        val t = tick(price, assetClass)
        return BigDecimal.valueOf(price).divide(t, 0, mode).multiply(t).toDouble()
    }
}
