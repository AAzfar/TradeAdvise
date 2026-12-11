package com.tradeadvise.app.data.remote.mock

import com.tradeadvise.app.data.remote.DailySuggestionDto
import com.tradeadvise.app.domain.model.AssetClass.CRYPTO
import com.tradeadvise.app.domain.model.AssetClass.MY_STOCK
import com.tradeadvise.app.domain.model.AssetClass.US_STOCK
import com.tradeadvise.app.domain.model.ShariahStatus.NON_SHARIAH
import com.tradeadvise.app.domain.model.ShariahStatus.SHARIAH_COMPLIANT
import com.tradeadvise.app.domain.model.ShariahStatus.UNVERIFIED
import java.time.LocalDate

/**
 * Illustrative sample data for offline development and first launch. Prices, yields, levels and
 * dates are examples, not live market data. Shariah classifications must be verified against the
 * latest SC SAC list (Bursa) or the user's chosen screening methodology before trading.
 */
object SampleMarketData {

    fun suggestions(date: LocalDate): List<DailySuggestionDto> {
        val d = date.toString()
        return listOf(
            // Bursa Malaysia
            DailySuggestionDto(
                id = "MY-5347", symbol = "TENAGA", name = "Tenaga Nasional Bhd", assetClass = MY_STOCK,
                shariahStatus = SHARIAH_COMPLIANT, shariahBasis = "SC SAC List",
                paysDividend = true, dividendYieldPercent = 3.4, exDividendDate = date.plusDays(7).toString(),
                hasAgm = true, agmDate = "2027-05-13", agmStatus = "Upcoming AGM",
                setupType = "Support Bounce", timeframe = "Daily / 4H",
                referencePrice = 13.42, keySupport = 13.20, keyResistance = 14.40,
                catalystNote = "Regulated-asset capex supports earnings visibility; tariff review headlines are the swing factor.",
                riskWarning = "Ex-dividend inside the next week. Price adjusts down by the dividend on the ex-date.",
                generatedDate = d,
            ),
            DailySuggestionDto(
                id = "MY-5258", symbol = "BIMB", name = "Bank Islam Malaysia Bhd", assetClass = MY_STOCK,
                shariahStatus = SHARIAH_COMPLIANT, shariahBasis = "SC SAC List",
                paysDividend = true, dividendYieldPercent = 6.1, exDividendDate = "2027-03-10",
                hasAgm = true, agmDate = "2027-04-28", agmStatus = "Upcoming AGM",
                setupType = "High-Volume Pullback", timeframe = "Daily",
                referencePrice = 2.45, keySupport = 2.38, keyResistance = 2.62,
                catalystNote = "Pullback to the 50-day average on rising volume; financing growth guidance due with Q4 results.",
                riskWarning = "Thin intraday liquidity. Use limit orders.",
                generatedDate = d,
            ),
            DailySuggestionDto(
                id = "MY-1155", symbol = "MAYBANK", name = "Malayan Banking Bhd", assetClass = MY_STOCK,
                shariahStatus = NON_SHARIAH, shariahBasis = "Not on SC SAC List (conventional banking)",
                paysDividend = true, dividendYieldPercent = 6.0, exDividendDate = "2027-03-03",
                hasAgm = true, agmDate = "2027-04-15", agmStatus = "Upcoming AGM",
                setupType = "Breakout Above Resistance", timeframe = "Daily / 4H",
                referencePrice = 10.36, keySupport = 10.10, keyResistance = 10.50,
                catalystNote = "Testing multi-month resistance; foreign fund inflows into banking heavyweights.",
                riskWarning = "Non-Shariah counter. Excluded when the Shariah Only filter is on.",
                generatedDate = d,
            ),
            DailySuggestionDto(
                id = "MY-5398", symbol = "GAMUDA", name = "Gamuda Bhd", assetClass = MY_STOCK,
                shariahStatus = SHARIAH_COMPLIANT, shariahBasis = "SC SAC List",
                paysDividend = true, dividendYieldPercent = 1.8, exDividendDate = null,
                hasAgm = true, agmDate = date.minusDays(6).toString(), agmStatus = "AGM Completed",
                setupType = "Breakout Above Resistance", timeframe = "Daily",
                referencePrice = 5.12, keySupport = 4.95, keyResistance = 5.20,
                catalystNote = "Order book replenishment from data-centre and infrastructure jobs.",
                riskWarning = "Extended from the 20-day average. Wait for a retest rather than chasing.",
                generatedDate = d,
            ),
            DailySuggestionDto(
                id = "MY-5296", symbol = "MRDIY", name = "MR D.I.Y. Group (M) Bhd", assetClass = MY_STOCK,
                shariahStatus = SHARIAH_COMPLIANT, shariahBasis = "SC SAC List",
                paysDividend = true, dividendYieldPercent = 2.6, exDividendDate = "2027-01-20",
                hasAgm = false, agmDate = null, agmStatus = null,
                setupType = "Support Bounce", timeframe = "Daily / 4H",
                referencePrice = 1.62, keySupport = 1.57, keyResistance = 1.78,
                catalystNote = "Year-end consumer spending; store expansion guidance.",
                riskWarning = "Consumer staples are rate-sensitive. Watch OPR commentary.",
                generatedDate = d,
            ),
            DailySuggestionDto(
                id = "MY-1295", symbol = "PBBANK", name = "Public Bank Bhd", assetClass = MY_STOCK,
                shariahStatus = NON_SHARIAH, shariahBasis = "Not on SC SAC List (conventional banking)",
                paysDividend = true, dividendYieldPercent = 5.0, exDividendDate = "2027-03-18",
                hasAgm = false, agmDate = null, agmStatus = null,
                setupType = "Support Bounce", timeframe = "Daily",
                referencePrice = 4.48, keySupport = 4.40, keyResistance = 4.70,
                catalystNote = "Holding long-term support; asset-quality metrics remain best-in-class.",
                riskWarning = "Low volatility. Targets may take weeks to reach.",
                generatedDate = d,
            ),
            DailySuggestionDto(
                id = "MY-5243", symbol = "VELESTO", name = "Velesto Energy Bhd", assetClass = MY_STOCK,
                shariahStatus = SHARIAH_COMPLIANT, shariahBasis = "SC SAC List",
                paysDividend = false, dividendYieldPercent = null, exDividendDate = null,
                hasAgm = false, agmDate = null, agmStatus = null,
                setupType = "Breakout Above Resistance", timeframe = "4H",
                referencePrice = 0.235, keySupport = 0.225, keyResistance = 0.265,
                catalystNote = "Rig utilisation and contract renewals; trades with Brent crude.",
                riskWarning = "Penny stock: half-sen ticks are a large % move and slippage is high.",
                generatedDate = d,
            ),

            // US Stocks
            DailySuggestionDto(
                id = "US-NVDA", symbol = "NVDA", name = "NVIDIA Corp", assetClass = US_STOCK,
                shariahStatus = SHARIAH_COMPLIANT, shariahBasis = "AAOIFI-based screen",
                paysDividend = true, dividendYieldPercent = 0.03, exDividendDate = null,
                hasAgm = false, agmDate = null, agmStatus = null,
                setupType = "High-Volume Pullback", timeframe = "Daily / 4H",
                referencePrice = 178.50, keySupport = 172.00, keyResistance = 196.00,
                catalystNote = "AI capex guidance from hyperscalers; pullback into prior breakout zone.",
                riskWarning = "High beta. Size down versus defensive names.",
                generatedDate = d,
            ),
            DailySuggestionDto(
                id = "US-MSFT", symbol = "MSFT", name = "Microsoft Corp", assetClass = US_STOCK,
                shariahStatus = SHARIAH_COMPLIANT, shariahBasis = "AAOIFI-based screen",
                paysDividend = true, dividendYieldPercent = 0.7, exDividendDate = date.plusDays(9).toString(),
                hasAgm = true, agmDate = date.minusDays(8).toString(), agmStatus = "AGM Completed",
                setupType = "Support Bounce", timeframe = "Daily",
                referencePrice = 488.00, keySupport = 480.00, keyResistance = 515.00,
                catalystNote = "Cloud growth re-acceleration narrative; holding rising trendline.",
                riskWarning = "Ex-dividend soon (small yield, minimal adjustment).",
                generatedDate = d,
            ),
            DailySuggestionDto(
                id = "US-JPM", symbol = "JPM", name = "JPMorgan Chase & Co", assetClass = US_STOCK,
                shariahStatus = NON_SHARIAH, shariahBasis = "Non-Shariah (interest-based banking)",
                paysDividend = true, dividendYieldPercent = 2.0, exDividendDate = "2027-01-06",
                hasAgm = false, agmDate = null, agmStatus = null,
                setupType = "Breakout Above Resistance", timeframe = "Daily",
                referencePrice = 312.00, keySupport = 304.00, keyResistance = 315.00,
                catalystNote = "Q4 earnings in mid-January; yield-curve steepening tailwind.",
                riskWarning = "Earnings within ~5 weeks. Plan exit before the print.",
                generatedDate = d,
            ),
            DailySuggestionDto(
                id = "US-TSLA", symbol = "TSLA", name = "Tesla Inc", assetClass = US_STOCK,
                shariahStatus = UNVERIFIED, shariahBasis = "Screening pending",
                paysDividend = false, dividendYieldPercent = null, exDividendDate = null,
                hasAgm = false, agmDate = null, agmStatus = null,
                setupType = "Support Bounce", timeframe = "4H",
                referencePrice = 412.00, keySupport = 395.00, keyResistance = 450.00,
                catalystNote = "Q4 delivery numbers in early January; autonomy event headlines.",
                riskWarning = "Very high volatility. Use the full stop distance in sizing.",
                generatedDate = d,
            ),

            // Crypto
            DailySuggestionDto(
                id = "CR-BTC", symbol = "BTC/USDT", name = "Bitcoin", assetClass = CRYPTO,
                shariahStatus = SHARIAH_COMPLIANT, shariahBasis = "Shariah digital-asset screen",
                setupType = "Support Bounce", timeframe = "Daily / 4H",
                referencePrice = 94_500.0, keySupport = 91_800.0, keyResistance = 101_000.0,
                catalystNote = "Spot ETF flows and FOMC decision next week.",
                riskWarning = "Weekend liquidity gaps. Avoid leverage.",
                generatedDate = d,
            ),
            DailySuggestionDto(
                id = "CR-ETH", symbol = "ETH/USDT", name = "Ethereum", assetClass = CRYPTO,
                shariahStatus = SHARIAH_COMPLIANT, shariahBasis = "Shariah digital-asset screen",
                setupType = "Breakout Above Resistance", timeframe = "4H",
                referencePrice = 3_420.0, keySupport = 3_300.0, keyResistance = 3_480.0,
                catalystNote = "Network upgrade roadmap; ETH/BTC ratio basing.",
                riskWarning = "Staking and DeFi yield products may not be Shariah-compliant. Spot only.",
                generatedDate = d,
            ),
            DailySuggestionDto(
                id = "CR-SOL", symbol = "SOL/USDT", name = "Solana", assetClass = CRYPTO,
                shariahStatus = UNVERIFIED, shariahBasis = "Screening pending",
                setupType = "High-Volume Pullback", timeframe = "4H",
                referencePrice = 182.0, keySupport = 174.0, keyResistance = 205.0,
                catalystNote = "Ecosystem activity strong; check the token unlock calendar.",
                riskWarning = "Unlock schedule can add supply. Verify before entry.",
                generatedDate = d,
            ),
            DailySuggestionDto(
                id = "CR-AAVE", symbol = "AAVE/USDT", name = "Aave", assetClass = CRYPTO,
                shariahStatus = NON_SHARIAH, shariahBasis = "Non-Shariah (interest-based lending protocol)",
                setupType = "Breakout Above Resistance", timeframe = "Daily",
                referencePrice = 312.0, keySupport = 296.0, keyResistance = 320.0,
                catalystNote = "Protocol revenue growth; governance fee-switch proposal.",
                riskWarning = "Core business is interest-based lending. Non-Shariah.",
                generatedDate = d,
            ),
        )
    }
}
