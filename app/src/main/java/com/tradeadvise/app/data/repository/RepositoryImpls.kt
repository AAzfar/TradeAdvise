package com.tradeadvise.app.data.repository

import com.tradeadvise.app.data.local.DefaultChecklistRules
import com.tradeadvise.app.data.local.dao.ChecklistRuleDao
import com.tradeadvise.app.data.local.dao.DailySuggestionDao
import com.tradeadvise.app.data.local.dao.TradePlanSessionDao
import com.tradeadvise.app.data.local.entity.DailySuggestionEntity
import com.tradeadvise.app.data.mapper.toDomain
import com.tradeadvise.app.data.mapper.toEntity
import com.tradeadvise.app.data.remote.WatchlistFetch
import com.tradeadvise.app.data.remote.WatchlistRemoteDataSource
import com.tradeadvise.app.di.IoDispatcher
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.ChecklistRule
import com.tradeadvise.app.domain.model.DailySuggestion
import com.tradeadvise.app.domain.model.ShariahStatus
import com.tradeadvise.app.domain.model.TradePlanSession
import com.tradeadvise.app.domain.model.TradeStatus
import com.tradeadvise.app.domain.repository.ChecklistRepository
import com.tradeadvise.app.domain.repository.RefreshResult
import com.tradeadvise.app.domain.repository.TradePlanRepository
import com.tradeadvise.app.domain.repository.WatchlistRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WatchlistRepositoryImpl @Inject constructor(
    private val dao: DailySuggestionDao,
    private val remote: WatchlistRemoteDataSource,
    private val clock: Clock,
    @IoDispatcher private val io: CoroutineDispatcher,
) : WatchlistRepository {

    /** Confirmed non-Shariah assets are never shown, including rows cached before they were excluded. */
    override fun observeSuggestions(): Flow<List<DailySuggestion>> =
        dao.observeAll().map { rows -> rows.filter { it.shariahStatus != ShariahStatus.NON_SHARIAH }.map { it.toDomain() } }

    override suspend fun refresh(): RefreshResult = withContext(io) {
        val today = LocalDate.now(clock)
        val cached = dao.getAll()
        val skip = quotaSkips(cached, remote.oncePerDay, today.toString())
        val fetch = remote.fetch(today, skip)
        val merged = mergeRefresh(cached, fetch, skip, clock.millis())
            ?: throw IOException(
                fetch.failures.entries.joinToString("; ") { (market, msg) -> "${market.label}: $msg" }
                    .ifBlank { "The watchlist service returned no suggestions for $today." },
            )
        dao.replaceAll(merged)
        RefreshResult(
            count = merged.size,
            warnings = fetch.failures.map { (market, msg) -> "${market.label} not updated: $msg" },
        )
    }

    override suspend fun refreshIfStale(maxAgeMillis: Long): RefreshResult? = withContext(io) {
        val latest = dao.latestFetchedAt() ?: 0L
        if (clock.millis() - latest < maxAgeMillis) return@withContext null
        refresh()
    }

    companion object {
        /** Quota-limited markets that already hold live data generated today are not fetched again. */
        fun quotaSkips(cached: List<DailySuggestionEntity>, oncePerDay: Set<AssetClass>, today: String): Set<AssetClass> =
            oncePerDay.filterTo(mutableSetOf()) { market ->
                cached.any { it.assetClass == market && it.dataSource != null && it.generatedDate == today }
            }

        /**
         * New rows for markets that were fetched, plus the cached rows of markets that were skipped or
         * failed. Returns null when nothing new arrived and every attempted market failed, so the
         * caller keeps the cache untouched.
         */
        fun mergeRefresh(
            cached: List<DailySuggestionEntity>,
            fetch: WatchlistFetch,
            skip: Set<AssetClass>,
            fetchedAt: Long,
        ): List<DailySuggestionEntity>? {
            if (fetch.suggestions.isEmpty() && fetch.failures.isNotEmpty()) return null
            if (fetch.suggestions.isEmpty() && skip.isEmpty()) return null
            val keep = skip + fetch.failures.keys
            val fresh = fetch.suggestions.filter { it.assetClass !in keep }.map { it.toEntity(fetchedAt) }
            return (fresh + cached.filter { it.assetClass in keep })
                .filter { it.shariahStatus != ShariahStatus.NON_SHARIAH }
        }
    }
}

@Singleton
class ChecklistRepositoryImpl @Inject constructor(
    private val dao: ChecklistRuleDao,
    @IoDispatcher private val io: CoroutineDispatcher,
) : ChecklistRepository {

    override fun observeRulesFor(assetClass: AssetClass): Flow<List<ChecklistRule>> =
        dao.observeApplicable(assetClass).map { rows -> rows.map { it.toDomain() }.sortedForDisplay() }

    override fun observeRulesInScope(scope: AssetClass?): Flow<List<ChecklistRule>> {
        val source = if (scope == null) dao.observeUniversal() else dao.observeForAssetClassOnly(scope)
        return source.map { rows -> rows.map { it.toDomain() }.sortedForDisplay() }
    }

    override suspend fun upsert(rule: ChecklistRule) = withContext(io) {
        val toSave = if (rule.id == 0L) {
            // New rules go to the bottom of their category within their scope.
            val siblings = siblingsOf(rule.assetClass, rule)
            rule.copy(orderIndex = (siblings.maxOfOrNull { it.orderIndex } ?: -1) + 1)
        } else rule
        dao.upsert(toSave.toEntity())
        Unit
    }

    override suspend fun delete(rule: ChecklistRule) = withContext(io) {
        dao.delete(rule.toEntity())
    }

    override suspend fun setMandatory(rule: ChecklistRule, mandatory: Boolean) = withContext(io) {
        dao.setMandatory(rule.id, mandatory)
    }

    override suspend fun move(rule: ChecklistRule, direction: Int) = withContext(io) {
        val siblings = siblingsOf(rule.assetClass, rule)
        val from = siblings.indexOfFirst { it.id == rule.id }
        val to = from + direction
        if (from < 0 || to !in siblings.indices) return@withContext
        val reordered = siblings.toMutableList().apply { add(to, removeAt(from)) }
        dao.updateAll(reordered.mapIndexed { index, entity -> entity.copy(orderIndex = index) })
    }

    override suspend fun resetToDefaults() = withContext(io) {
        dao.replaceAll(DefaultChecklistRules.build())
    }

    private suspend fun siblingsOf(scope: AssetClass?, rule: ChecklistRule) =
        if (scope == null) dao.universalInCategory(rule.category) else dao.scopedInCategory(scope, rule.category)

    /** Category order first, universal rules before asset-specific ones, then the user's ordering. */
    private fun List<ChecklistRule>.sortedForDisplay(): List<ChecklistRule> = sortedWith(
        compareBy<ChecklistRule>({ it.category.ordinal }, { if (it.assetClass == null) 0 else 1 }, { it.orderIndex }, { it.id }),
    )
}

@Singleton
class TradePlanRepositoryImpl @Inject constructor(
    private val dao: TradePlanSessionDao,
    private val clock: Clock,
    @IoDispatcher private val io: CoroutineDispatcher,
) : TradePlanRepository {

    override fun observeSessions(): Flow<List<TradePlanSession>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun save(session: TradePlanSession): Long = withContext(io) {
        dao.insert(session.toEntity())
    }

    override suspend fun updateStatus(id: Long, status: TradeStatus) = withContext(io) {
        if (status == TradeStatus.EXECUTED) dao.markExecuted(id, clock.millis()) else dao.updateStatus(id, status)
    }

    override suspend fun delete(id: Long) = withContext(io) {
        dao.delete(id)
    }
}
