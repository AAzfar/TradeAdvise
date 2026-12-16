package com.tradeadvise.app.data.repository

import android.content.Context
import com.tradeadvise.app.BuildConfig
import com.tradeadvise.app.data.remote.stocks.TrackRecordApi
import com.tradeadvise.app.data.remote.stocks.TrackRecordDto
import com.tradeadvise.app.data.remote.stocks.TrackRecordParser
import com.tradeadvise.app.domain.trade.TrackRecord
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The latest buy-setup track record (see [TrackRecord]). Cached in SharedPreferences so the watchlist
 * shows it offline; the file changes weekly, so it's fetched again at most every [MAX_AGE_MS].
 * Failures keep the cached copy and are not reported: the line is extra information, not a feature
 * worth an error message.
 */
@Singleton
class TrackRecordStore @Inject constructor(
    @ApplicationContext context: Context,
    private val api: TrackRecordApi,
    private val json: Json,
    private val clock: Clock,
) {
    private val prefs = context.getSharedPreferences("track_record", Context.MODE_PRIVATE)
    private val url = TrackRecordParser.resolveUrl(BuildConfig.TRACK_RECORD_URL, BuildConfig.STOCK_FEED_URL)

    private val _record = MutableStateFlow(cached())
    val record: StateFlow<TrackRecord?> = _record.asStateFlow()

    suspend fun refresh(force: Boolean = false) {
        if (url.isBlank()) return
        if (!force && clock.millis() - prefs.getLong(KEY_FETCHED, 0L) < MAX_AGE_MS) return
        try {
            val dto = api.get(url)
            prefs.edit()
                .putString(KEY_JSON, json.encodeToString(TrackRecordDto.serializer(), dto))
                .putLong(KEY_FETCHED, clock.millis())
                .apply()
            _record.value = TrackRecordParser.toDomain(dto)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep the cached copy.
        }
    }

    private fun cached(): TrackRecord? = prefs.getString(KEY_JSON, null)?.let { raw ->
        runCatching { TrackRecordParser.toDomain(json.decodeFromString(TrackRecordDto.serializer(), raw)) }.getOrNull()
    }

    private companion object {
        const val KEY_JSON = "json"
        const val KEY_FETCHED = "fetched_at"
        const val MAX_AGE_MS = 12 * 60 * 60 * 1000L
    }
}
