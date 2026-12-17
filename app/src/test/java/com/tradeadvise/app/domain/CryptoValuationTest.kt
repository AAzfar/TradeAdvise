package com.tradeadvise.app.domain

import com.tradeadvise.app.domain.market.Candle
import com.tradeadvise.app.domain.market.CoinMetrics
import com.tradeadvise.app.domain.market.CryptoValuation
import com.tradeadvise.app.domain.model.ValuationTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoValuationTest {

    private fun flat(days: Int, close: Double = 100.0) = List(days) { Candle(it.toLong(), close, close, close, close, 1.0, it.toLong()) }

    private val healthy = CoinMetrics(mvrv = 0.87, marketCap = 9e11, circulatingShare = 1.0, usageRatio = 1.0, usageBasis = "active addresses")

    private fun tag(m: CoinMetrics, price: Double = 65.0, days: Int = 200) = CryptoValuation.evaluate(m, flat(days), price)?.tag

    @Test fun lowMvrvAndMayerWithSteadyUseIsUndervalued() {
        val v = CryptoValuation.evaluate(healthy, flat(200), 65.0)!!
        assertEquals(ValuationTag.UNDERVALUED, v.tag)
        assertTrue(v.note, v.note.startsWith("Cheap on MVRV 0.87, Mayer Multiple 0.65."))
    }

    @Test fun oneSignalIsNotEnough() {
        assertNull(tag(healthy.copy(mvrv = 1.4)))
        assertNull(tag(healthy, price = 120.0))
    }

    @Test fun mayerNeedsHistoryAndALargeCoin() {
        assertNull(tag(healthy, days = 199))
        assertNull(tag(healthy.copy(marketCap = 5e8)))
        assertNull(tag(healthy.copy(marketCap = null)))
    }

    @Test fun growingUseCountsOnlyWhilePriceIsFlatOrDown() {
        val small = healthy.copy(marketCap = 5e8, usageRatio = 1.2)
        assertEquals(ValuationTag.UNDERVALUED, tag(small, price = 100.0))
        assertNull(tag(small, price = 120.0))
    }

    @Test fun fallingUseOrLockedSupplyIsATrapRisk() {
        assertEquals(ValuationTag.VALUE_TRAP_RISK, tag(healthy.copy(usageRatio = 0.6)))
        val v = CryptoValuation.evaluate(healthy.copy(circulatingShare = 0.64), flat(200), 65.0)!!
        assertEquals(ValuationTag.VALUE_TRAP_RISK, v.tag)
        assertTrue(v.note, v.note.contains("36% of the supply is still to be released"))
    }

    @Test fun missingChecksBlockTheTag() {
        assertNull(tag(healthy.copy(usageRatio = null)))
        assertNull(tag(healthy.copy(circulatingShare = null)))
    }
}
