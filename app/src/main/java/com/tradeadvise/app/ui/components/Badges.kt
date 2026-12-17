package com.tradeadvise.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.ShariahStatus
import com.tradeadvise.app.domain.model.TradeStatus
import com.tradeadvise.app.domain.model.ValuationTag
import com.tradeadvise.app.ui.theme.AgmBlue
import com.tradeadvise.app.ui.theme.Brand
import com.tradeadvise.app.ui.theme.DividendGold
import com.tradeadvise.app.ui.theme.LossRed
import com.tradeadvise.app.ui.theme.NonShariahRed
import com.tradeadvise.app.ui.theme.ProfitGreen
import com.tradeadvise.app.ui.theme.ShariahGreen
import com.tradeadvise.app.ui.theme.UnverifiedGrey
import com.tradeadvise.app.ui.theme.WarningAmber
import com.tradeadvise.app.ui.util.Formatters

@Composable
fun MetaBadge(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    filled: Boolean = false,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = if (filled) color.copy(alpha = 0.22f) else color.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, color.copy(alpha = if (filled) 0.8f else 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(12.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(text, color = color, style = MaterialTheme.typography.labelSmall)
        }
    }
}

fun ShariahStatus.color(): Color = when (this) {
    ShariahStatus.SHARIAH_COMPLIANT -> ShariahGreen
    ShariahStatus.NON_SHARIAH -> NonShariahRed
    ShariahStatus.UNVERIFIED -> UnverifiedGrey
}

@Composable
fun ShariahBadge(status: ShariahStatus, modifier: Modifier = Modifier, basis: String? = null) {
    val icon = when (status) {
        ShariahStatus.SHARIAH_COMPLIANT -> Icons.Default.Check
        ShariahStatus.NON_SHARIAH -> Icons.Default.Close
        ShariahStatus.UNVERIFIED -> Icons.Default.Info
    }
    val text = if (basis.isNullOrBlank() || status == ShariahStatus.NON_SHARIAH) status.label else "${status.label} · $basis"
    MetaBadge(
        text = text,
        color = status.color(),
        icon = icon,
        filled = status == ShariahStatus.SHARIAH_COMPLIANT,
        modifier = modifier,
    )
}

@Composable
fun DividendBadge(paysDividend: Boolean, yieldPercent: Double?, modifier: Modifier = Modifier) {
    if (paysDividend) {
        val text = if (yieldPercent != null) "Dividend · ${Formatters.percent(yieldPercent, 1)} est." else "Dividend Payer"
        MetaBadge(text, DividendGold, modifier, icon = Icons.Default.Star)
    } else {
        MetaBadge("No Regular Dividend", UnverifiedGrey, modifier)
    }
}

@Composable
fun ExDividendBadge(exDividendDate: String, modifier: Modifier = Modifier) {
    MetaBadge("Ex-div: ${Formatters.isoDate(exDividendDate)}", DividendGold, modifier)
}

@Composable
fun AgmBadge(hasAgm: Boolean, agmDate: String?, agmStatus: String?, modifier: Modifier = Modifier) {
    if (!hasAgm) {
        MetaBadge("AGM: Not announced", UnverifiedGrey, modifier)
        return
    }
    val completed = agmStatus?.contains("completed", ignoreCase = true) == true
    val text = when {
        completed -> "AGM Completed" + (agmDate?.let { " · ${Formatters.isoDate(it)}" } ?: "")
        agmDate != null -> "AGM: ${Formatters.isoDate(agmDate)}"
        else -> "AGM Scheduled"
    }
    MetaBadge(text, if (completed) UnverifiedGrey else AgmBlue, modifier, icon = Icons.Default.DateRange)
}

@Composable
fun MalaysiaVenueBadge(venue: String?, modifier: Modifier = Modifier) {
    if (venue != null) {
        MetaBadge("MY: $venue", AgmBlue, modifier, icon = Icons.Default.Check)
    } else {
        MetaBadge("Not on Luno MY", WarningAmber, modifier, icon = Icons.Default.Info)
    }
}

@Composable
fun ValuationBadge(tag: ValuationTag, modifier: Modifier = Modifier) {
    when (tag) {
        ValuationTag.UNDERVALUED -> MetaBadge(tag.label, ProfitGreen, modifier, icon = Icons.Default.Check, filled = true)
        ValuationTag.VALUE_TRAP_RISK -> MetaBadge(tag.label, WarningAmber, modifier, icon = Icons.Default.Warning)
    }
}

@Composable
fun AssetClassBadge(assetClass: AssetClass, modifier: Modifier = Modifier) {
    MetaBadge(assetClass.label, Brand, modifier)
}

@Composable
fun TradeStatusBadge(status: TradeStatus, modifier: Modifier = Modifier) {
    val color = when (status) {
        TradeStatus.DRAFT -> WarningAmber
        TradeStatus.APPROVED -> Brand
        TradeStatus.EXECUTED -> AgmBlue
        TradeStatus.CANCELLED -> LossRed
    }
    MetaBadge(status.label, color, modifier, filled = true)
}

/**
 * Shariah badge for every asset, plus dividend / ex-dividend / AGM chips for stocks only.
 * Crypto never shows the stock-only chips.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssetMetaBadges(
    assetClass: AssetClass,
    shariahStatus: ShariahStatus,
    shariahBasis: String?,
    paysDividend: Boolean?,
    dividendYieldPercent: Double?,
    exDividendDate: String?,
    hasAgm: Boolean?,
    agmDate: String?,
    agmStatus: String?,
    modifier: Modifier = Modifier,
    showAssetClass: Boolean = false,
    /** Crypto only: show where it trades in Malaysia (null venue = not listed on Luno MY). */
    showMalaysiaVenue: Boolean = false,
    malaysiaVenue: String? = null,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (showAssetClass) AssetClassBadge(assetClass)
        ShariahBadge(shariahStatus, basis = shariahBasis)
        if (!assetClass.isStock && showMalaysiaVenue) MalaysiaVenueBadge(malaysiaVenue)
        if (assetClass.isStock) {
            DividendBadge(paysDividend == true, dividendYieldPercent)
            if (paysDividend == true && exDividendDate != null) ExDividendBadge(exDividendDate)
            if (hasAgm == null) MetaBadge("AGM: no data", UnverifiedGrey) else AgmBadge(hasAgm, agmDate, agmStatus)
        }
    }
}
