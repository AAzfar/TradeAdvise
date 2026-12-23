package com.tradeadvise.app.data

import com.tradeadvise.app.data.remote.crypto.BitgetCandleParser
import com.tradeadvise.app.data.remote.crypto.BitgetCandlesResponse
import com.tradeadvise.app.data.remote.crypto.CryptoAssetCatalog
import com.tradeadvise.app.data.remote.crypto.CryptoProvider
import com.tradeadvise.app.domain.model.ShariahStatus
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoCatalogTest {

    private val byBase = CryptoAssetCatalog.assets.associateBy { it.base }

    @Test fun tickersAreUnique() {
        assertEquals(CryptoAssetCatalog.assets.size, byBase.size)
    }

    @Test fun requestedCoinsAreTrackedButFlaggedAsNotOnLunoMy() {
        for (base in listOf("BAT", "BGB", "HTX", "NEXO", "PI", "WLD")) {
            val asset = byBase.getValue(base)
            assertNull("$base should not claim a Malaysian venue", asset.malaysiaVenue)
            assertEquals(ShariahStatus.UNVERIFIED, asset.shariahStatus)
        }
        // Not listed on Binance, so they must come from Bitget.
        listOf("BGB", "HTX", "PI", "HNT").forEach { assertEquals(it, CryptoProvider.BITGET, byBase.getValue(it).provider) }
    }

    @Test fun ambiguousTickersAreExcluded() {
        assertFalse("SONIC collides with a different token on Bitget", "SONIC" in byBase)
        assertFalse("TON has no live USDT market on either provider", "TON" in byBase)
    }

    @Test fun lunoCoinsAreMarkedAvailableInMalaysia() {
        val luno = CryptoAssetCatalog.assets.filter { it.malaysiaVenue == CryptoAssetCatalog.LUNO_MY }
        assertEquals(50, luno.size)
        assertTrue(luno.any { it.base == "BTC" })
    }

    @Test fun noConfirmedNonShariahAssetsAnywhere() {
        assertFalse("AAVE was removed as non-Shariah", "AAVE" in byBase)
        assertTrue(CryptoAssetCatalog.assets.none { it.shariahStatus == ShariahStatus.NON_SHARIAH })
        val sample = com.tradeadvise.app.data.remote.mock.SampleMarketData.suggestions(java.time.LocalDate.of(2026, 12, 15))
        assertTrue(sample.none { it.shariahStatus == ShariahStatus.NON_SHARIAH })
    }

    @Test fun parsesBitgetCandlesAndDerivesCloseTime() {
        val raw = """{"code":"00000","msg":"success","data":[
            ["1796918400000","1.2967","1.3002","1.293","1.2964","1279130.2201","1659390.1","1659390.1"],
            ["1796832000000","1.3175","1.3184","1.2966","1.2967","3547164.685","4638129.0","4638129.0"]]}"""
        val candles = BitgetCandleParser.parse(Json.decodeFromString<BitgetCandlesResponse>(raw))
        assertEquals(2, candles.size)
        assertEquals(1796832000000L, candles.first().openTime) // sorted oldest first
        assertEquals(1796832000000L + 86_400_000L - 1, candles.first().closeTime)
        assertEquals(1.2964, candles.last().close, 1e-12)
    }

    @Test(expected = IllegalStateException::class)
    fun bitgetErrorCodeThrows() {
        BitgetCandleParser.parse(BitgetCandlesResponse(code = "40034", msg = "Parameter does not exist"))
    }
}
