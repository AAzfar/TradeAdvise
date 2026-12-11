package com.tradeadvise.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.tradeadvise.app.data.local.dao.ChecklistRuleDao
import com.tradeadvise.app.data.local.dao.DailySuggestionDao
import com.tradeadvise.app.data.local.dao.TradePlanSessionDao
import com.tradeadvise.app.data.local.entity.ChecklistRuleEntity
import com.tradeadvise.app.data.local.entity.DailySuggestionEntity
import com.tradeadvise.app.data.local.entity.TradePlanSessionEntity
import com.tradeadvise.app.data.mapper.toEntity
import com.tradeadvise.app.data.remote.mock.SampleMarketData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import javax.inject.Provider

@Database(
    entities = [
        ChecklistRuleEntity::class,
        TradePlanSessionEntity::class,
        DailySuggestionEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun checklistRuleDao(): ChecklistRuleDao
    abstract fun dailySuggestionDao(): DailySuggestionDao
    abstract fun tradePlanSessionDao(): TradePlanSessionDao

    companion object {
        const val NAME = "tradeadvise.db"
    }
}

/**
 * Pre-populates default checklist rules and a starter watchlist the first time the database is
 * created, so the app is fully usable offline on first launch. DAOs are resolved lazily via
 * [Provider] because the database instance does not exist yet when the callback is built.
 */
class SeedDatabaseCallback(
    private val ruleDao: Provider<ChecklistRuleDao>,
    private val suggestionDao: Provider<DailySuggestionDao>,
    private val scope: CoroutineScope,
    private val clock: Clock,
) : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) {
        super.onCreate(db)
        scope.launch {
            ruleDao.get().insertAll(DefaultChecklistRules.build())
            val now = clock.millis()
            suggestionDao.get().insertAll(
                SampleMarketData.suggestions(LocalDate.now(clock)).map { it.toEntity(fetchedAt = now) },
            )
        }
    }
}
