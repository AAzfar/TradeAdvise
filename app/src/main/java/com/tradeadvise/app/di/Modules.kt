package com.tradeadvise.app.di

import android.content.Context
import androidx.room.Room
import com.tradeadvise.app.BuildConfig
import com.tradeadvise.app.data.local.AppDatabase
import com.tradeadvise.app.data.local.SeedDatabaseCallback
import com.tradeadvise.app.data.local.dao.ChecklistRuleDao
import com.tradeadvise.app.data.local.dao.DailySuggestionDao
import com.tradeadvise.app.data.local.dao.TradePlanSessionDao
import com.tradeadvise.app.data.remote.LiveWatchlistDataSource
import com.tradeadvise.app.data.remote.MockWatchlistDataSource
import com.tradeadvise.app.data.remote.crypto.BinanceMarketApi
import com.tradeadvise.app.data.remote.crypto.BitgetMarketApi
import com.tradeadvise.app.data.remote.stocks.FmpApi
import com.tradeadvise.app.data.remote.stocks.StockFeedApi
import com.tradeadvise.app.data.remote.stocks.TrackRecordApi
import com.tradeadvise.app.data.remote.stocks.FmpApiKeyInterceptor
import com.tradeadvise.app.data.remote.RetrofitWatchlistDataSource
import com.tradeadvise.app.data.remote.WatchlistApi
import com.tradeadvise.app.data.remote.WatchlistRemoteDataSource
import com.tradeadvise.app.data.repository.ChecklistRepositoryImpl
import com.tradeadvise.app.data.repository.TradePlanRepositoryImpl
import com.tradeadvise.app.data.repository.WatchlistRepositoryImpl
import com.tradeadvise.app.domain.repository.ChecklistRepository
import com.tradeadvise.app.domain.repository.TradePlanRepository
import com.tradeadvise.app.domain.repository.WatchlistRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.time.Clock
import java.util.concurrent.TimeUnit
import javax.inject.Provider
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun provideClock(): Clock = Clock.systemDefaultZone()

    @Provides @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides @Singleton @ApplicationScope
    fun provideApplicationScope(@IoDispatcher io: CoroutineDispatcher): CoroutineScope =
        CoroutineScope(SupervisorJob() + io)

    @Provides @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
        ruleDao: Provider<ChecklistRuleDao>,
        suggestionDao: Provider<DailySuggestionDao>,
        @ApplicationScope scope: CoroutineScope,
        clock: Clock,
    ): AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME)
        .addCallback(SeedDatabaseCallback(ruleDao, suggestionDao, scope, clock))
        .addMigrations(
            AppDatabase.MIGRATION_1_2,
            AppDatabase.MIGRATION_2_3,
            AppDatabase.MIGRATION_3_4,
            AppDatabase.MIGRATION_4_5,
        )
        .build()

    @Provides fun provideChecklistRuleDao(db: AppDatabase): ChecklistRuleDao = db.checklistRuleDao()
    @Provides fun provideDailySuggestionDao(db: AppDatabase): DailySuggestionDao = db.dailySuggestionDao()
    @Provides fun provideTradePlanSessionDao(db: AppDatabase): TradePlanSessionDao = db.tradePlanSessionDao()
}

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides @Singleton
    fun provideOkHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .addInterceptor(
            HttpLoggingInterceptor().apply {
                level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE
            },
        )
        // After logging, so the API key is added past the point where URLs are logged.
        .addInterceptor(FmpApiKeyInterceptor(BuildConfig.FMP_API_KEY))
        .build()

    @Provides @Singleton
    fun provideRetrofit(client: OkHttpClient, json: Json): Retrofit = Retrofit.Builder()
        .baseUrl(BuildConfig.WATCHLIST_BASE_URL)
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()

    @Provides @Singleton
    fun provideWatchlistApi(retrofit: Retrofit): WatchlistApi = retrofit.create(WatchlistApi::class.java)

    /** Exchange calls pass an absolute @Url, so they share this Retrofit instance regardless of base URL. */
    @Provides @Singleton
    fun provideBinanceMarketApi(retrofit: Retrofit): BinanceMarketApi = retrofit.create(BinanceMarketApi::class.java)

    @Provides @Singleton
    fun provideBitgetMarketApi(retrofit: Retrofit): BitgetMarketApi = retrofit.create(BitgetMarketApi::class.java)

    @Provides @Singleton
    fun provideFmpApi(retrofit: Retrofit): FmpApi = retrofit.create(FmpApi::class.java)

    @Provides @Singleton
    fun provideStockFeedApi(retrofit: Retrofit): StockFeedApi = retrofit.create(StockFeedApi::class.java)

    @Provides @Singleton
    fun provideTrackRecordApi(retrofit: Retrofit): TrackRecordApi = retrofit.create(TrackRecordApi::class.java)

    /**
     * - USE_MOCK_WATCHLIST = false: everything comes from your own backend (WatchlistApi).
     * - else USE_LIVE_DATA = true: live crypto (Binance / Bitget); Bursa + US from the daily stock
     *   feed if stocks.feedUrl is set, else US from FMP if fmp.apiKey is set; sample data otherwise.
     * - else: all sample data (fully offline).
     */
    @Provides @Singleton
    fun provideWatchlistRemoteDataSource(
        mock: Provider<MockWatchlistDataSource>,
        backend: Provider<RetrofitWatchlistDataSource>,
        liveData: Provider<LiveWatchlistDataSource>,
    ): WatchlistRemoteDataSource = when {
        !BuildConfig.USE_MOCK_WATCHLIST -> backend.get()
        BuildConfig.USE_LIVE_DATA -> liveData.get()
        else -> mock.get()
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds abstract fun bindWatchlistRepository(impl: WatchlistRepositoryImpl): WatchlistRepository
    @Binds abstract fun bindChecklistRepository(impl: ChecklistRepositoryImpl): ChecklistRepository
    @Binds abstract fun bindTradePlanRepository(impl: TradePlanRepositoryImpl): TradePlanRepository
}
