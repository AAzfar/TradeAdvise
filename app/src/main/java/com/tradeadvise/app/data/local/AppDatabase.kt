package com.tradeadvise.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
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
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun checklistRuleDao(): ChecklistRuleDao
    abstract fun dailySuggestionDao(): DailySuggestionDao
    abstract fun tradePlanSessionDao(): TradePlanSessionDao

    companion object {
        const val NAME = "tradeadvise.db"

        /** v2: daily_suggestions gains dataSource (live vs sample) and malaysiaVenue. Journal and rules are untouched. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE daily_suggestions ADD COLUMN dataSource TEXT")
                db.execSQL("ALTER TABLE daily_suggestions ADD COLUMN malaysiaVenue TEXT")
            }
        }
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
    companion object {
        const val SEED_FETCHED_AT = 0L
    }

    override fun onCreate(db: SupportSQLiteDatabase) {
        super.onCreate(db)
        scope.launch {
            ruleDao.get().insertAll(DefaultChecklistRules.build())
            // fetchedAt = 0 marks the seed as never fetched, so the first watchlist open refreshes it.
            suggestionDao.get().insertAll(
                SampleMarketData.suggestions(LocalDate.now(clock)).map { it.toEntity(fetchedAt = SEED_FETCHED_AT) },
            )
        }
    }
}
