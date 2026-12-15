package com.tradeadvise.app.ui.util

import com.tradeadvise.app.domain.model.AssetClass
import java.math.BigDecimal
import java.math.MathContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

object Formatters {
    private val dateFmt = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    private val dateTimeFmt = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH)
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

    /** "2027-04-15" -> "15 Apr 2027". Returns the raw string if it isn't ISO formatted. */
    fun isoDate(iso: String?): String? = iso?.let {
        runCatching { LocalDate.parse(it).format(dateFmt) }.getOrDefault(it)
    }

    fun dateTime(epochMillis: Long): String =
        Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(dateTimeFmt)

    fun time(epochMillis: Long): String =
        Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(timeFmt)

    fun price(value: Double?, assetClass: AssetClass): String {
        if (value == null) return "—"
        if (assetClass == AssetClass.CRYPTO && value != 0.0 && abs(value) < 1.0) {
            // Micro-priced tokens (e.g. HTX ≈ 0.0000013) need significant figures, not fixed decimals.
            val sig = BigDecimal.valueOf(value).round(MathContext(CRYPTO_SIG_FIGS)).stripTrailingZeros().toPlainString()
            return "${assetClass.currencySymbol}$sig"
        }
        val decimals = priceDecimals(value, assetClass)
        return "${assetClass.currencySymbol}${String.format(Locale.US, "%,.${decimals}f", value)}"
    }

    fun money(value: Double?, assetClass: AssetClass): String {
        if (value == null) return "—"
        return "${assetClass.currencySymbol}${String.format(Locale.US, "%,.2f", value)}"
    }

    fun quantity(size: Double?, assetClass: AssetClass): String {
        if (size == null) return "—"
        return when (assetClass) {
            AssetClass.MY_STOCK -> {
                val shares = size.toLong()
                "${String.format(Locale.US, "%,d", shares)} shares (${shares / 100} lots)"
            }
            AssetClass.US_STOCK -> "${trim(String.format(Locale.US, "%,.4f", size))} sh"
            AssetClass.CRYPTO -> "${trim(String.format(Locale.US, "%,.6f", size))} units"
        }
    }

    fun ratio(rr: Double?): String = rr?.let { "1 : ${String.format(Locale.US, "%.2f", it)}" } ?: "—"

    fun percent(value: Double?, decimals: Int = 2): String =
        value?.let { "${String.format(Locale.US, "%.${decimals}f", it)}%" } ?: "—"

    /** Plain decimal for pre-filling editable fields: full precision, no exponent, no grouping. */
    fun plain(value: Double): String = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

    private const val CRYPTO_SIG_FIGS = 4

    private fun priceDecimals(value: Double, assetClass: AssetClass): Int = when (assetClass) {
        AssetClass.MY_STOCK -> if (abs(value) < 1.0) 3 else 2
        AssetClass.US_STOCK -> 2
        AssetClass.CRYPTO -> when {
            abs(value) < 1.0 -> 6
            abs(value) < 100.0 -> 4
            else -> 2
        }
    }

    private fun trim(s: String): String = if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
}

/** Lenient numeric parse for text fields: accepts "1,000.50" and trailing whitespace. */
fun String.toAmountOrNull(): Double? = replace(",", "").trim().toDoubleOrNull()
