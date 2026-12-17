package com.tradeadvise.app.domain.model

enum class AssetClass(val label: String, val currencySymbol: String) {
    MY_STOCK("Bursa (MY)", "RM"),
    US_STOCK("US Stocks", "$"),
    CRYPTO("Crypto", "$");

    /** Dividend and AGM metadata only applies to listed equities. */
    val isStock: Boolean get() = this != CRYPTO
}

enum class ShariahStatus(val label: String) {
    SHARIAH_COMPLIANT("Shariah-Compliant"),
    NON_SHARIAH("Non-Shariah"),
    UNVERIFIED("Unverified"),
}

/** Valuation label, set only when the data supports it; null on a suggestion = not cheap, or not enough data. */
enum class ValuationTag(val label: String) {
    UNDERVALUED("Undervalued"),
    /** Cheap on the same measures, but the business or network is shrinking. */
    VALUE_TRAP_RISK("Value trap risk"),
}

enum class RuleCategory(val displayName: String) {
    RISK("Risk & Sizing"),
    SETUP("Setup & Liquidity"),
    CATALYST("Catalysts & Discipline"),
    SHARIAH("Shariah & Corporate Events"),
}

/** How an executed trade ended, recorded automatically from prices. null on a plan = still open. */
enum class TradeOutcome(val label: String) {
    TARGET_HIT("Target hit"),
    STOPPED_OUT("Stopped out"),
}

enum class TradeStatus(val label: String) {
    DRAFT("Draft"),
    APPROVED("Approved"),
    EXECUTED("Executed"),
    CANCELLED("Cancelled"),
}

/**
 * Checklist rules the app can evaluate from market data and the trade plan. Stored by name on the
 * rule; anything else stays a manual tick.
 */
enum class AutoCheck {
    RISK_CAP,
    STOP_AT_INVALIDATION,
    SETUP_PLAYBOOK,
    TREND_ALIGNED,
    LIQUIDITY,
    SHARIAH_LIST,
    EX_DIVIDEND,
}
