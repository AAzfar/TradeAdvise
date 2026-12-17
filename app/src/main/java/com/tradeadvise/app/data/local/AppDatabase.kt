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
    version = 5,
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

        /**
         * v3: daily_suggestions gains the candle metrics behind each setup, and checklist_rules gains
         * autoCheck. Default rules the user has not edited are tagged by title, so the automation
         * applies without resetting the user's rules.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf("atr", "sma20", "sma50", "avgDailyValue", "volumeRatio").forEach {
                    db.execSQL("ALTER TABLE daily_suggestions ADD COLUMN $it REAL")
                }
                db.execSQL("ALTER TABLE checklist_rules ADD COLUMN autoCheck TEXT")
                DefaultChecklistRules.AUTO_CHECK_TITLES.forEach { (title, check) ->
                    db.execSQL(
                        "UPDATE checklist_rules SET autoCheck = ? WHERE isDefault = 1 AND title = ?",
                        arrayOf<Any>(check.name, title),
                    )
                }
            }
        }

        /** v4: trade_plan_sessions gains automatic outcomes; daily_suggestions gains the last daily bar. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trade_plan_sessions ADD COLUMN executedAt INTEGER")
                db.execSQL("ALTER TABLE trade_plan_sessions ADD COLUMN outcome TEXT")
                db.execSQL("ALTER TABLE trade_plan_sessions ADD COLUMN exitPrice REAL")
                db.execSQL("ALTER TABLE trade_plan_sessions ADD COLUMN closedAt INTEGER")
                listOf("barOpen", "barHigh", "barLow").forEach {
                    db.execSQL("ALTER TABLE daily_suggestions ADD COLUMN $it REAL")
                }
            }
        }

        /** v5: daily_suggestions gains the valuation tag and its explanation. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE daily_suggestions ADD COLUMN valuationTag TEXT")
                db.execSQL("ALTER TABLE daily_suggestions ADD COLUMN valuationNote TEXT")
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
