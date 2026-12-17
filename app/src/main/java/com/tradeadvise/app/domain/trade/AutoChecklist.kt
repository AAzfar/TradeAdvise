package com.tradeadvise.app.domain.trade

import com.tradeadvise.app.domain.market.SetupAnalyzer
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.AutoCheck
import com.tradeadvise.app.domain.model.ShariahStatus
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.util.Locale

/** What the app knows about the market for one asset, from live candles or the daily feed. */
data class MarketContext(
    val assetClass: AssetClass,
    val shariahStatus: ShariahStatus,
    val shariahBasis: String?,
    val lastPrice: Double?,
    val setupType: String?,
    val keySupport: Double?,
    val keyResistance: Double?,
    val atr: Double?,
    val sma20: Double?,
    val sma50: Double?,
    /** Average daily traded value in the quote currency. */
    val avgDailyValue: Double?,
    val exDividendDate: String?,
)

enum class AutoStatus {
    /** Data confirms the rule: ticked automatically. */
    PASS,

    /** Data contradicts the rule: unticked, and a mandatory one blocks the gate. */
    FAIL,

    /** Data can't settle it (missing, or needs judgement): left to a manual tick. */
    REVIEW,
}

data class AutoResult(val status: AutoStatus, val evidence: String)

/**
 * Evaluates checklist rules tagged with an [AutoCheck] from market data and the trade plan.
 * Every result carries the numbers behind it, so the user can see why a rule passed or failed.
 */
object AutoChecklist {
    /** The stop may sit up to this many ATRs below support; further means a wider stop than needed. */
    const val MAX_STOP_BELOW_SUPPORT_ATR = 1.0

    /** Position value at most this share of average daily turnover. */
    const val MAX_SHARE_OF_DAILY_VALUE = 0.01

    fun evaluate(
        check: AutoCheck,
        m: MarketContext,
        inputs: TradeInputs,
        calc: TradeCalculation,
        today: LocalDate,
    ): AutoResult = when (check) {
        AutoCheck.RISK_CAP -> riskCap(inputs)
        AutoCheck.STOP_AT_INVALIDATION -> stopAtInvalidation(m, inputs, calc)
        AutoCheck.SETUP_PLAYBOOK -> setupPlaybook(m)
        AutoCheck.TREND_ALIGNED -> trendAligned(m)
        AutoCheck.LIQUIDITY -> liquidity(m, calc)
        AutoCheck.SHARIAH_LIST -> shariah(m)
        AutoCheck.EX_DIVIDEND -> exDividend(m, today)
    }

    private fun riskCap(inputs: TradeInputs): AutoResult {
        val risk = inputs.riskPercent
        val cap = PositionSizingCalculator.MAX_RISK_PERCENT
        return if (risk > 0.0 && risk <= cap + 1e-9) {
            AutoResult(AutoStatus.PASS, "Risk is ${pct(risk)} of capital (cap ${pct(cap)}).")
        } else {
            AutoResult(AutoStatus.FAIL, "Risk is ${pct(risk)} of capital, above the ${pct(cap)} cap.")
        }
    }

    private fun stopAtInvalidation(m: MarketContext, inputs: TradeInputs, calc: TradeCalculation): AutoResult {
        val stop = inputs.stopLossPrice?.takeIf { it > 0.0 }
            ?: return AutoResult(AutoStatus.REVIEW, "Enter a stop-loss to check it against support.")
        val support = m.keySupport
        val atr = m.atr
        if (support == null || atr == null || atr <= 0.0) {
            return AutoResult(AutoStatus.REVIEW, "No support or volatility data: check the chart.")
        }
        if (calc.direction == TradeDirection.SHORT) {
            return AutoResult(AutoStatus.REVIEW, "Short plan: check the stop against resistance yourself.")
        }
        if (stop >= support) {
            return AutoResult(
                AutoStatus.FAIL,
                "Stop ${num(stop)} is at or above support ${num(support)}: a normal test of support would hit it.",
            )
        }
        val atrs = (support - stop) / atr
        // A stop rounded down to the tick may sit up to one tick further than the ATR limit.
        val tick = PriceTicks.tick(stop, m.assetClass).toDouble()
        return if (support - stop <= MAX_STOP_BELOW_SUPPORT_ATR * atr + tick + 1e-9) {
            AutoResult(AutoStatus.PASS, "Stop ${num(stop)} is ${dec(atrs, 2)} ATR below support ${num(support)}.")
        } else {
            AutoResult(
                AutoStatus.FAIL,
                "Stop ${num(stop)} is ${dec(atrs, 1)} ATR below support ${num(support)}: wider than the invalidation " +
                    "level needs (max ${dec(MAX_STOP_BELOW_SUPPORT_ATR, 1)} ATR).",
            )
        }
    }

    private fun setupPlaybook(m: MarketContext): AutoResult {
        val setup = m.setupType ?: return AutoResult(AutoStatus.REVIEW, "No setup data for a manual entry.")
        return if (setup == SetupAnalyzer.SETUP_RANGE) {
            AutoResult(AutoStatus.FAIL, "Today's daily candles show no trigger (range).")
        } else {
            AutoResult(AutoStatus.PASS, "$setup on the daily chart.")
        }
    }

    private fun trendAligned(m: MarketContext): AutoResult {
        val price = m.lastPrice
        val sma20 = m.sma20
        val sma50 = m.sma50
        if (price == null || sma20 == null || sma50 == null) {
            return AutoResult(AutoStatus.REVIEW, "Not enough history for the 50-day average.")
        }
        val text = "Price ${num(price)} vs 50-day average ${num(sma50)}; 20-day ${num(sma20)}."
        if (m.setupType == SetupAnalyzer.SETUP_VOLUME_BREAKOUT) {
            // The volume breakout rule was tested without a trend filter: ADX above 25 or a squeeze replaces it.
            return AutoResult(AutoStatus.PASS, "Volume breakout: trend strength (ADX) or a squeeze stands in for the moving averages. $text")
        }
        return if (price > sma50 && sma20 > sma50) {
            AutoResult(AutoStatus.PASS, "Uptrend. $text")
        } else {
            AutoResult(AutoStatus.FAIL, "Trend not aligned for a long. $text")
        }
    }

    private fun liquidity(m: MarketContext, calc: TradeCalculation): AutoResult {
        val adv = m.avgDailyValue?.takeIf { it > 0.0 }
            ?: return AutoResult(AutoStatus.REVIEW, "No turnover data: check the order book.")
        val ccy = m.assetClass.currencySymbol
        val value = calc.positionValue?.takeIf { it > 0.0 }
            ?: return AutoResult(
                AutoStatus.REVIEW,
                "Average turnover is $ccy ${compact(adv)} a day. Size the position to compare.",
            )
        val share = value / adv
        val sharePct = if (share * 100.0 < 0.01) "under 0.01" else dec(share * 100.0, 2)
        val text = "Position $ccy ${compact(value)} is $sharePct% of average daily turnover ($ccy ${compact(adv)})."
        return if (share <= MAX_SHARE_OF_DAILY_VALUE) {
            AutoResult(AutoStatus.PASS, text)
        } else {
            AutoResult(AutoStatus.FAIL, "$text Keep it under ${dec(MAX_SHARE_OF_DAILY_VALUE * 100.0, 0)}%.")
        }
    }

    private fun shariah(m: MarketContext): AutoResult {
        val basis = m.shariahBasis.orEmpty()
        return when {
            m.shariahStatus == ShariahStatus.NON_SHARIAH -> AutoResult(AutoStatus.FAIL, "Not Shariah-compliant. $basis".trim())
            basis.isBlank() || basis.equals("Self-declared", ignoreCase = true) ->
                AutoResult(AutoStatus.REVIEW, "Self-declared status: verify it against the latest list.")
            m.shariahStatus == ShariahStatus.SHARIAH_COMPLIANT -> AutoResult(AutoStatus.PASS, "Shariah-compliant: $basis.")
            else -> AutoResult(AutoStatus.REVIEW, "Unverified ($basis): check it yourself.")
        }
    }

    private fun exDividend(m: MarketContext, today: LocalDate): AutoResult {
        val days = TradeGatekeeper.daysUntil(m.exDividendDate, today)
            ?: return AutoResult(AutoStatus.REVIEW, "No upcoming ex-date in the data: check company announcements.")
        return when {
            days < 0 -> AutoResult(AutoStatus.REVIEW, "Last known ex-date has passed: check for the next one.")
            days <= TradeGatekeeper.EX_DIVIDEND_WARNING_DAYS ->
                AutoResult(AutoStatus.REVIEW, "Ex-date ${m.exDividendDate} is in $days day(s): decide whether to avoid it or hold for the dividend.")
            else -> AutoResult(AutoStatus.PASS, "Next ex-date ${m.exDividendDate} is $days days away.")
        }
    }

    internal fun num(v: Double): String =
        if (kotlin.math.abs(v) < 1.0) {
            BigDecimal(v).round(MathContext(4)).stripTrailingZeros().toPlainString()
        } else {
            BigDecimal(v).setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        }

    private fun pct(v: Double) = "${dec(v, 2)}%"
    private fun dec(v: Double, d: Int) = String.format(Locale.US, "%.${d}f", v)

    private fun compact(v: Double): String = when {
        v >= 1e9 -> "${dec(v / 1e9, 2)}B"
        v >= 1e6 -> "${dec(v / 1e6, 2)}M"
        v >= 1e3 -> "${dec(v / 1e3, 1)}K"
        else -> dec(v, 0)
    }
}
