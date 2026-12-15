package com.tradeadvise.app.ui

import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.ui.util.Formatters
import org.junit.Assert.assertEquals
import org.junit.Test

class FormattersTest {

    @Test fun microPricedCryptoKeepsSignificantFigures() {
        assertEquals("$0.000001301", Formatters.price(1.301e-6, AssetClass.CRYPTO))
        assertEquals("$0.04859", Formatters.price(0.048587, AssetClass.CRYPTO))
    }

    @Test fun regularPricesUnchanged() {
        assertEquals("$46,786.49", Formatters.price(46786.49, AssetClass.CRYPTO))
        assertEquals("RM0.235", Formatters.price(0.235, AssetClass.MY_STOCK))
        assertEquals("$178.50", Formatters.price(178.5, AssetClass.US_STOCK))
    }

    @Test fun plainNeverUsesExponentOrDropsDigits() {
        assertEquals("0.000001301", Formatters.plain(1.301e-6))
        assertEquals("94500", Formatters.plain(94_500.0))
        assertEquals("13.42", Formatters.plain(13.42))
    }
}
