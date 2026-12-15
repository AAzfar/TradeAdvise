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

enum class RuleCategory(val displayName: String) {
    RISK("Risk & Sizing"),
    SETUP("Setup & Liquidity"),
    CATALYST("Catalysts & Discipline"),
    SHARIAH("Shariah & Corporate Events"),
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
