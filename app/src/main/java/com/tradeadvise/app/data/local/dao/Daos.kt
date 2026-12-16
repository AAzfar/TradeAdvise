package com.tradeadvise.app.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.tradeadvise.app.data.local.entity.ChecklistRuleEntity
import com.tradeadvise.app.data.local.entity.DailySuggestionEntity
import com.tradeadvise.app.data.local.entity.TradePlanSessionEntity
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.RuleCategory
import com.tradeadvise.app.domain.model.TradeOutcome
import com.tradeadvise.app.domain.model.TradeStatus
import kotlinx.coroutines.flow.Flow

@Dao
abstract class ChecklistRuleDao {
    @Query("SELECT * FROM checklist_rules WHERE assetClass IS NULL OR assetClass = :assetClass ORDER BY orderIndex ASC, id ASC")
    abstract fun observeApplicable(assetClass: AssetClass): Flow<List<ChecklistRuleEntity>>

    @Query("SELECT * FROM checklist_rules WHERE assetClass IS NULL ORDER BY orderIndex ASC, id ASC")
    abstract fun observeUniversal(): Flow<List<ChecklistRuleEntity>>

    @Query("SELECT * FROM checklist_rules WHERE assetClass = :assetClass ORDER BY orderIndex ASC, id ASC")
    abstract fun observeForAssetClassOnly(assetClass: AssetClass): Flow<List<ChecklistRuleEntity>>

    @Query("SELECT * FROM checklist_rules WHERE assetClass IS NULL AND category = :category ORDER BY orderIndex ASC, id ASC")
    abstract suspend fun universalInCategory(category: RuleCategory): List<ChecklistRuleEntity>

    @Query("SELECT * FROM checklist_rules WHERE assetClass = :assetClass AND category = :category ORDER BY orderIndex ASC, id ASC")
    abstract suspend fun scopedInCategory(assetClass: AssetClass, category: RuleCategory): List<ChecklistRuleEntity>

    @Query("SELECT COUNT(*) FROM checklist_rules")
    abstract suspend fun count(): Int

    @Upsert
    abstract suspend fun upsert(rule: ChecklistRuleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertAll(rules: List<ChecklistRuleEntity>)

    @Update
    abstract suspend fun updateAll(rules: List<ChecklistRuleEntity>)

    @Query("UPDATE checklist_rules SET isMandatory = :mandatory WHERE id = :id")
    abstract suspend fun setMandatory(id: Long, mandatory: Boolean)

    @Delete
    abstract suspend fun delete(rule: ChecklistRuleEntity)

    @Query("DELETE FROM checklist_rules")
    abstract suspend fun deleteAll()

    @Transaction
    open suspend fun replaceAll(rules: List<ChecklistRuleEntity>) {
        deleteAll()
        insertAll(rules)
    }
}

@Dao
abstract class DailySuggestionDao {
    @Query("SELECT * FROM daily_suggestions ORDER BY assetClass ASC, symbol ASC")
    abstract fun observeAll(): Flow<List<DailySuggestionEntity>>

    @Query("SELECT COUNT(*) FROM daily_suggestions")
    abstract suspend fun count(): Int

    @Query("SELECT * FROM daily_suggestions")
    abstract suspend fun getAll(): List<DailySuggestionEntity>

    @Query("SELECT MAX(fetchedAt) FROM daily_suggestions")
    abstract suspend fun latestFetchedAt(): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertAll(items: List<DailySuggestionEntity>)

    @Query("DELETE FROM daily_suggestions")
    abstract suspend fun deleteAll()

    /** Atomically swaps the cached watchlist so observers never see an empty intermediate state. */
    @Transaction
    open suspend fun replaceAll(items: List<DailySuggestionEntity>) {
        deleteAll()
        insertAll(items)
    }
}

@Dao
interface TradePlanSessionDao {
    @Query("SELECT * FROM trade_plan_sessions ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<TradePlanSessionEntity>>

    @Query("SELECT * FROM trade_plan_sessions")
    suspend fun getAll(): List<TradePlanSessionEntity>

    @Insert
    suspend fun insert(session: TradePlanSessionEntity): Long

    @Query("UPDATE trade_plan_sessions SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: Long, status: TradeStatus)

    /** Marks a plan executed and stamps the time once; outcome tracking starts from it. */
    @Query("UPDATE trade_plan_sessions SET status = 'EXECUTED', executedAt = COALESCE(executedAt, :at) WHERE id = :id")
    suspend fun markExecuted(id: Long, at: Long)

    @Query("UPDATE trade_plan_sessions SET outcome = :outcome, exitPrice = :exitPrice, closedAt = :closedAt WHERE id = :id AND outcome IS NULL")
    suspend fun setOutcome(id: Long, outcome: TradeOutcome, exitPrice: Double, closedAt: Long)

    @Query("DELETE FROM trade_plan_sessions WHERE id = :id")
    suspend fun delete(id: Long)
}
