package com.tradeadvise.app.data.local

import com.tradeadvise.app.data.local.entity.ChecklistRuleEntity
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.AutoCheck
import com.tradeadvise.app.domain.model.AssetClass.CRYPTO
import com.tradeadvise.app.domain.model.AssetClass.MY_STOCK
import com.tradeadvise.app.domain.model.AssetClass.US_STOCK
import com.tradeadvise.app.domain.model.RuleCategory
import com.tradeadvise.app.domain.model.RuleCategory.CATALYST
import com.tradeadvise.app.domain.model.RuleCategory.RISK
import com.tradeadvise.app.domain.model.RuleCategory.SETUP
import com.tradeadvise.app.domain.model.RuleCategory.SHARIAH

/** Built-in pre-trade checklist. Users can edit, reorder, delete, or reset these from Settings. */
object DefaultChecklistRules {
    /** Default rule titles and their auto-checks; the v3 migration uses this to tag existing rules. */
    val AUTO_CHECK_TITLES: Map<String, AutoCheck> = mapOf(
        "Risk per trade is 2% of capital or less" to AutoCheck.RISK_CAP,
        "Stop-loss sits at the technical invalidation level" to AutoCheck.STOP_AT_INVALIDATION,
        "Setup matches a documented playbook pattern" to AutoCheck.SETUP_PLAYBOOK,
        "Higher-timeframe trend is aligned" to AutoCheck.TREND_ALIGNED,
        "Liquidity is adequate for my size" to AutoCheck.LIQUIDITY,
        "Shariah status verified from the latest list" to AutoCheck.SHARIAH_LIST,
        "Listed on the latest SC SAC Shariah-compliant list" to AutoCheck.SHARIAH_LIST,
        "Ex-dividend date reviewed" to AutoCheck.EX_DIVIDEND,
        "Exchange liquidity and order-book depth reviewed" to AutoCheck.LIQUIDITY,
    )


    fun build(): List<ChecklistRuleEntity> {
        val rules = mutableListOf<ChecklistRuleEntity>()
        val counters = mutableMapOf<Pair<AssetClass?, RuleCategory>, Int>()

        fun add(
            assetClass: AssetClass?,
            category: RuleCategory,
            title: String,
            description: String,
            mandatory: Boolean,
            auto: AutoCheck? = null,
        ) {
            val key = assetClass to category
            val index = counters.getOrDefault(key, 0)
            counters[key] = index + 1
            rules += ChecklistRuleEntity(
                assetClass = assetClass,
                category = category,
                title = title,
                description = description,
                isMandatory = mandatory,
                orderIndex = index,
                isDefault = true,
                autoCheck = auto?.name,
            )
        }

        // Universal: Risk & Sizing
        add(null, RISK, "Risk per trade is 2% of capital or less", "Position is sized from the stop distance, not from conviction.", true, AutoCheck.RISK_CAP)
        add(null, RISK, "Stop-loss sits at the technical invalidation level", "Below support (long) or above resistance (short). Not an arbitrary % away.", true, AutoCheck.STOP_AT_INVALIDATION)
        add(null, RISK, "Daily / weekly loss limit not breached", "If today's max drawdown is hit, no new trades.", true)
        add(null, RISK, "Total open risk across positions is within limits", "Correlated positions count as one bigger bet.", false)

        // Universal: Setup & Liquidity
        add(null, SETUP, "Setup matches a documented playbook pattern", "Support bounce, breakout, or pullback with defined trigger rules.", true, AutoCheck.SETUP_PLAYBOOK)
        add(null, SETUP, "Higher-timeframe trend is aligned", "Daily structure supports the 4H / intraday entry.", false, AutoCheck.TREND_ALIGNED)
        add(null, SETUP, "Liquidity is adequate for my size", "Average daily volume comfortably absorbs entry and exit.", true, AutoCheck.LIQUIDITY)

        // Universal: Catalysts & Discipline
        add(null, CATALYST, "Economic / news calendar checked", "No major rate decision or CPI print inside the entry window unless planned.", true)
        add(null, CATALYST, "Not revenge trading or chasing FOMO", "Entry is planned, not a reaction to a missed move or a loss.", true)
        add(null, CATALYST, "Exit plan written before entry", "Know where to scale out, trail, or abandon before clicking buy.", false)

        // Universal: Shariah & Corporate Events
        add(null, SHARIAH, "Shariah status verified from the latest list", "Status can change at each semi-annual review. Do not rely on memory.", false, AutoCheck.SHARIAH_LIST)

        // Bursa Malaysia
        add(MY_STOCK, SHARIAH, "Listed on the latest SC SAC Shariah-compliant list", "Securities Commission Malaysia SAC list is updated every May and November.", false, AutoCheck.SHARIAH_LIST)
        add(MY_STOCK, SETUP, "Bid/ask spread is within 1–2 ticks", "Avoid thinly traded counters where a market order slips several bids.", true)
        add(MY_STOCK, CATALYST, "Quarterly results date checked on Bursa announcements", "Avoid holding through results unless that is the thesis.", true)

        // US Stocks
        add(US_STOCK, SHARIAH, "Passes an AAOIFI-based business & financial-ratio screen", "Debt, interest income, and non-permissible revenue below thresholds.", false)
        add(US_STOCK, SETUP, "Pre-market gap and relative volume checked", "Large gaps change the R:R of a planned level.", false)
        add(US_STOCK, CATALYST, "Earnings date is not inside the planned holding period", "Earnings gaps can skip straight through a stop.", true)

        // Stocks: dividend and AGM corporate events
        for (stock in listOf(MY_STOCK, US_STOCK)) {
            add(stock, SHARIAH, "Ex-dividend date reviewed", "Price drops by the dividend on the ex-date. Either avoid the window or intend to capture the entitlement.", true, AutoCheck.EX_DIVIDEND)
            add(stock, SHARIAH, "AGM / EGM date and proposals reviewed", "Rights issues, private placements, or bonus issues tabled at meetings can move price.", false)
        }

        // Crypto
        add(CRYPTO, RISK, "Spot only: no leverage, margin, or perpetuals", "Leverage and funding-rate products add liquidation risk and are generally not Shariah-compliant.", true)
        add(CRYPTO, SETUP, "Exchange liquidity and order-book depth reviewed", "Use a regulated exchange (e.g. an SC-registered DAX in Malaysia).", false, AutoCheck.LIQUIDITY)
        add(CRYPTO, CATALYST, "Token unlock / emission schedule checked", "Large unlocks within the holding period add supply pressure.", true)
        add(CRYPTO, SHARIAH, "Token utility and project screened for Shariah", "Exclude interest-based lending, gambling, or speculative-only tokens.", false)

        return rules
    }
}
