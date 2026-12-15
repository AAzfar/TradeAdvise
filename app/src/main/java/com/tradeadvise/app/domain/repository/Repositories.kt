package com.tradeadvise.app.domain.repository

import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.ChecklistRule
import com.tradeadvise.app.domain.model.DailySuggestion
import com.tradeadvise.app.domain.model.TradePlanSession
import com.tradeadvise.app.domain.model.TradeStatus
import kotlinx.coroutines.flow.Flow

interface WatchlistRepository {
    /** Offline-first: always emits the cached suggestions from Room. */
    fun observeSuggestions(): Flow<List<DailySuggestion>>

    /**
     * Fetches today's suggestions and updates the cache. Markets that fail keep their cached rows
     * and are reported in [RefreshResult.warnings]; throws only if nothing could be updated.
     */
    suspend fun refresh(): RefreshResult

    /** Refreshes only if the cache is empty, is the first-launch seed, or is older than [maxAgeMillis]; null if it didn't. */
    suspend fun refreshIfStale(maxAgeMillis: Long): RefreshResult?
}

data class RefreshResult(val count: Int, val warnings: List<String> = emptyList())

interface ChecklistRepository {
    /** Universal rules plus the rules specific to [assetClass], in display order. */
    fun observeRulesFor(assetClass: AssetClass): Flow<List<ChecklistRule>>

    /** Rules whose scope is exactly [scope] (null = universal rules). Used by the settings screen. */
    fun observeRulesInScope(scope: AssetClass?): Flow<List<ChecklistRule>>

    suspend fun upsert(rule: ChecklistRule)
    suspend fun delete(rule: ChecklistRule)
    suspend fun setMandatory(rule: ChecklistRule, mandatory: Boolean)

    /** Moves a rule one slot up (-1) or down (+1) within its scope and category. */
    suspend fun move(rule: ChecklistRule, direction: Int)
    suspend fun resetToDefaults()
}

interface TradePlanRepository {
    fun observeSessions(): Flow<List<TradePlanSession>>
    suspend fun save(session: TradePlanSession): Long
    suspend fun updateStatus(id: Long, status: TradeStatus)
    suspend fun delete(id: Long)
}
