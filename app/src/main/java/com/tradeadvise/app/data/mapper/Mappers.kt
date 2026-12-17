package com.tradeadvise.app.data.mapper

import com.tradeadvise.app.data.local.entity.ChecklistRuleEntity
import com.tradeadvise.app.data.local.entity.DailySuggestionEntity
import com.tradeadvise.app.data.local.entity.TradePlanSessionEntity
import com.tradeadvise.app.data.remote.DailySuggestionDto
import com.tradeadvise.app.domain.model.AutoCheck
import com.tradeadvise.app.domain.model.ChecklistRule
import com.tradeadvise.app.domain.model.ChecklistSnapshotItem
import com.tradeadvise.app.domain.model.DailySuggestion
import com.tradeadvise.app.domain.model.TradePlanSession
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private val snapshotJson = Json { ignoreUnknownKeys = true }
private val snapshotSerializer = ListSerializer(ChecklistSnapshotItem.serializer())

fun ChecklistRuleEntity.toDomain() = ChecklistRule(
    id = id,
    assetClass = assetClass,
    category = category,
    title = title,
    description = description,
    isMandatory = isMandatory,
    orderIndex = orderIndex,
    autoCheck = autoCheck?.let { name -> AutoCheck.entries.firstOrNull { it.name == name } },
)

fun ChecklistRule.toEntity(isDefault: Boolean = false) = ChecklistRuleEntity(
    id = id,
    assetClass = assetClass,
    category = category,
    title = title,
    description = description,
    isMandatory = isMandatory,
    orderIndex = orderIndex,
    isDefault = isDefault,
    autoCheck = autoCheck?.name,
)

fun DailySuggestionDto.toEntity(fetchedAt: Long) = DailySuggestionEntity(
    id = id,
    symbol = symbol,
    name = name,
    assetClass = assetClass,
    shariahStatus = shariahStatus,
    shariahBasis = shariahBasis,
    // Dividend/AGM metadata is stock-only: normalise to null for crypto regardless of payload.
    paysDividend = if (assetClass.isStock) paysDividend ?: false else null,
    dividendYieldPercent = if (assetClass.isStock) dividendYieldPercent else null,
    exDividendDate = if (assetClass.isStock) exDividendDate else null,
    hasAgm = if (assetClass.isStock) hasAgm else null, // null = provider has no AGM data
    agmDate = if (assetClass.isStock) agmDate else null,
    agmStatus = if (assetClass.isStock) agmStatus else null,
    setupType = setupType,
    timeframe = timeframe,
    referencePrice = referencePrice,
    keySupport = keySupport,
    keyResistance = keyResistance,
    catalystNote = catalystNote,
    riskWarning = riskWarning,
    generatedDate = generatedDate,
    fetchedAt = fetchedAt,
    dataSource = dataSource,
    malaysiaVenue = if (assetClass.isStock) null else malaysiaVenue,
    atr = atr,
    sma20 = sma20,
    sma50 = sma50,
    avgDailyValue = avgDailyValue,
    volumeRatio = volumeRatio,
    barOpen = barOpen,
    barHigh = barHigh,
    barLow = barLow,
    valuationTag = valuationTag,
    valuationNote = valuationNote,
)

fun DailySuggestionEntity.toDomain() = DailySuggestion(
    id = id,
    symbol = symbol,
    name = name,
    assetClass = assetClass,
    shariahStatus = shariahStatus,
    shariahBasis = shariahBasis,
    paysDividend = paysDividend,
    dividendYieldPercent = dividendYieldPercent,
    exDividendDate = exDividendDate,
    hasAgm = hasAgm,
    agmDate = agmDate,
    agmStatus = agmStatus,
    setupType = setupType,
    timeframe = timeframe,
    referencePrice = referencePrice,
    keySupport = keySupport,
    keyResistance = keyResistance,
    catalystNote = catalystNote,
    riskWarning = riskWarning,
    generatedDate = generatedDate,
    fetchedAt = fetchedAt,
    dataSource = dataSource,
    malaysiaVenue = if (assetClass.isStock) null else malaysiaVenue,
    atr = atr,
    sma20 = sma20,
    sma50 = sma50,
    avgDailyValue = avgDailyValue,
    volumeRatio = volumeRatio,
    barOpen = barOpen,
    barHigh = barHigh,
    barLow = barLow,
    valuationTag = valuationTag,
    valuationNote = valuationNote,
)

fun TradePlanSession.toEntity() = TradePlanSessionEntity(
    id = id,
    symbol = symbol,
    assetClass = assetClass,
    shariahStatus = shariahStatus,
    shariahBasis = shariahBasis,
    paysDividend = paysDividend,
    dividendYieldPercent = dividendYieldPercent,
    exDividendDate = exDividendDate,
    hasUpcomingAgm = hasUpcomingAgm,
    agmDate = agmDate,
    accountCapital = accountCapital,
    riskPercentage = riskPercentage,
    riskAmount = riskAmount,
    entryPrice = entryPrice,
    stopLossPrice = stopLossPrice,
    takeProfitPrice = takeProfitPrice,
    calculatedPositionSize = calculatedPositionSize,
    calculatedRiskRewardRatio = calculatedRiskRewardRatio,
    passedAllMandatoryChecks = passedAllMandatoryChecks,
    status = status,
    notes = notes,
    checklistSnapshotJson = snapshotJson.encodeToString(snapshotSerializer, checklistSnapshot),
    createdAt = createdAt,
    executedAt = executedAt,
    outcome = outcome,
    exitPrice = exitPrice,
    closedAt = closedAt,
)

fun TradePlanSessionEntity.toDomain() = TradePlanSession(
    id = id,
    symbol = symbol,
    assetClass = assetClass,
    shariahStatus = shariahStatus,
    shariahBasis = shariahBasis,
    paysDividend = paysDividend,
    dividendYieldPercent = dividendYieldPercent,
    exDividendDate = exDividendDate,
    hasUpcomingAgm = hasUpcomingAgm,
    agmDate = agmDate,
    accountCapital = accountCapital,
    riskPercentage = riskPercentage,
    riskAmount = riskAmount,
    entryPrice = entryPrice,
    stopLossPrice = stopLossPrice,
    takeProfitPrice = takeProfitPrice,
    calculatedPositionSize = calculatedPositionSize,
    calculatedRiskRewardRatio = calculatedRiskRewardRatio,
    passedAllMandatoryChecks = passedAllMandatoryChecks,
    status = status,
    notes = notes,
    checklistSnapshot = try {
        snapshotJson.decodeFromString(snapshotSerializer, checklistSnapshotJson)
    } catch (e: SerializationException) {
        emptyList()
    } catch (e: IllegalArgumentException) {
        emptyList()
    },
    createdAt = createdAt,
    executedAt = executedAt,
    outcome = outcome,
    exitPrice = exitPrice,
    closedAt = closedAt,
)
