package com.tradeadvise.app.domain.trade

import com.tradeadvise.app.domain.model.DailySuggestion
import com.tradeadvise.app.domain.model.TradePlanSession
import com.tradeadvise.app.domain.model.TradeStatus
import kotlin.math.max
import kotlin.math.min

/** Title and text of one notification. */
data class AlertMessage(val title: String, val text: String)

/** The morning notification: today's buy setups, best first. */
object MorningDigest {
    const val NAMED = 3

    /** null when there is no buy setup today: no notification is better than an empty one. */
    fun build(suggestions: List<DailySuggestion>): AlertMessage? {
        val ranks = PickRanker.rank(suggestions)
        val buys = suggestions
            .mapNotNull { s -> ranks[s.id]?.takeIf { it.actionable }?.let { s to it } }
            .sortedBy { it.second.position }
        if (buys.isEmpty()) return null
        val named = buys.take(NAMED).joinToString(", ") { (s, r) -> "#${r.position} ${s.symbol}" }
        val more = buys.size - NAMED
        return AlertMessage(
            title = if (buys.size == 1) "1 buy setup today" else "${buys.size} buy setups today",
            text = if (more > 0) "$named and $more more" else named,
        )
    }
}

enum class PlanAlertType { ENTRY, STOP, TARGET }

data class PlanAlert(val type: PlanAlertType, val message: AlertMessage)

/** What the last check saw for one plan: its price, and the alerts already sent (sent once each). */
data class PlanAlertState(val lastPrice: Double? = null, val fired: Set<String> = emptySet())

/**
 * Price alerts for logged long plans.
 * - Approved (not yet bought): entry reached, stop hit before entry (setup failed), target reached
 *   before entry (the move happened without you).
 * - Executed (in the trade): stop hit, target reached.
 * Each alert is sent once per plan and status. Entry needs a previous price, so the first check of a
 * plan only records its price; stop and target are levels and can fire on the first check.
 */
object PlanAlerts {
    val ACTIVE = setOf(TradeStatus.APPROVED, TradeStatus.EXECUTED)

    fun evaluate(
        plan: TradePlanSession,
        price: Double,
        state: PlanAlertState,
        formatPrice: (Double) -> String,
    ): Pair<List<PlanAlert>, PlanAlertState> {
        if (plan.status !in ACTIVE || price <= 0.0) return emptyList<PlanAlert>() to state
        val approved = plan.status == TradeStatus.APPROVED
        val sym = plan.symbol
        val now = formatPrice(price)
        val stop = formatPrice(plan.stopLossPrice)
        val target = formatPrice(plan.takeProfitPrice)
        val entry = formatPrice(plan.entryPrice)

        val hits = mutableListOf<PlanAlert>()
        when {
            price <= plan.stopLossPrice -> hits += PlanAlert(
                PlanAlertType.STOP,
                if (approved) {
                    AlertMessage("$sym fell to your stop", "Now $now, stop $stop. The setup failed before entry: cancel or re-plan it.")
                } else {
                    AlertMessage("$sym hit your stop", "Now $now, stop $stop. Exit as planned.")
                },
            )
            price >= plan.takeProfitPrice -> hits += PlanAlert(
                PlanAlertType.TARGET,
                if (approved) {
                    AlertMessage("$sym reached your target before entry", "Now $now, target $target. The move happened without you: don't chase it.")
                } else {
                    AlertMessage("$sym reached your target", "Now $now, target $target. Take profit as planned.")
                },
            )
            approved && state.lastPrice != null &&
                plan.entryPrice in min(state.lastPrice, price)..max(state.lastPrice, price) -> hits += PlanAlert(
                PlanAlertType.ENTRY,
                AlertMessage("$sym reached your entry", "Now $now, entry $entry, stop $stop, target $target. Re-check the setup before you buy."),
            )
        }

        val fresh = hits.filter { key(plan.status, it.type) !in state.fired }
        return fresh to PlanAlertState(
            lastPrice = price,
            fired = state.fired + fresh.map { key(plan.status, it.type) },
        )
    }

    private fun key(status: TradeStatus, type: PlanAlertType) = "${status.name}:${type.name}"

    /** Base ticker of a crypto plan: "BTC/USDT", "BTCUSDT" and "btc" all give "BTC". */
    fun cryptoBase(symbol: String): String =
        symbol.trim().uppercase().substringBefore('/').removeSuffix("USDT")
}
