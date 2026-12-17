package com.tradeadvise.app.data.remote.stocks

import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.trade.TrackRecord
import com.tradeadvise.app.domain.trade.TrackRecordStats
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Url
import java.time.LocalDate

/** history/track_record.json, written weekly by .github/workflows/rank-check.yml. */
@Serializable
data class TrackRecordDto(
    val schemaVersion: Int,
    val generatedAt: String = "",
    val source: String = "backtest",
    val rule: TrackRecordRuleDto = TrackRecordRuleDto(),
    val from: String? = null,
    val to: String? = null,
    val tradingDays: Int = 0,
    val horizonDays: Int = 0,
    val buySetups: TrackRecordStatsDto? = null,
    val byMarket: Map<String, TrackRecordStatsDto> = emptyMap(),
    val volumeBreakouts: TrackRecordStatsDto? = null,
    val includesCosts: Boolean = false,
)

@Serializable
data class TrackRecordRuleDto(
    val stopBufferAtr: Double = 0.0,
    val minRiskReward: Double = 0.0,
    val breakoutPenalty: Double = 0.0,
    /** Absent in files written before volume breakouts existed. */
    val volumeBreakout: VolumeBreakoutRuleDto? = null,
)

@Serializable
data class VolumeBreakoutRuleDto(
    val stopAtr: Double = 0.0,
    val targetR: Double = 0.0,
    val holdDays: Int = 0,
)

@Serializable
data class TrackRecordStatsDto(
    val trades: Int,
    val avgR: Double,
    val totalR: Double = 0.0,
    val winRatePercent: Double = 0.0,
    val targetHitPercent: Double = 0.0,
    val stoppedPercent: Double = 0.0,
)

interface TrackRecordApi {
    @GET
    suspend fun get(@Url url: String): TrackRecordDto
}

object TrackRecordParser {
    const val SUPPORTED_SCHEMA = 1

    /** Null when the file is from an unknown schema or has no finished buy setups. */
    fun toDomain(dto: TrackRecordDto): TrackRecord? {
        if (dto.schemaVersion != SUPPORTED_SCHEMA) return null
        val buys = dto.buySetups?.takeIf { it.trades > 0 } ?: return null
        return TrackRecord(
            source = dto.source,
            from = dto.from?.let(::dateOrNull),
            to = dto.to?.let(::dateOrNull),
            tradingDays = dto.tradingDays,
            buySetups = buys.toDomain(),
            byMarket = dto.byMarket.mapNotNull { (k, v) ->
                AssetClass.entries.firstOrNull { it.name == k }?.let { it to v.toDomain() }
            }.toMap(),
            stopBufferAtr = dto.rule.stopBufferAtr,
            minRiskReward = dto.rule.minRiskReward,
            volumeBreakouts = dto.volumeBreakouts?.takeIf { it.trades > 0 }?.toDomain(),
            volumeBreakoutRule = dto.rule.volumeBreakout?.let { Triple(it.stopAtr, it.targetR, it.holdDays) },
            includesCosts = dto.includesCosts,
        )
    }

    /**
     * Where to fetch the track record: [explicit] if set, else next to the stock feed on the same repo's
     * `history` branch (…/feed/daily_suggestions.json → …/history/track_record.json); "" if neither.
     * With the feed in a separate public repo (FEED_REPO), set the URL explicitly: the history branch
     * stays in this repo.
     */
    fun resolveUrl(explicit: String, feedUrl: String): String {
        if (explicit.isNotBlank()) return explicit.trim()
        val feed = feedUrl.trim()
        return if (feed.endsWith(FEED_SUFFIX)) feed.removeSuffix(FEED_SUFFIX) + TRACK_RECORD_SUFFIX else ""
    }

    private const val FEED_SUFFIX = "/feed/daily_suggestions.json"
    private const val TRACK_RECORD_SUFFIX = "/history/track_record.json"

    private fun TrackRecordStatsDto.toDomain() = TrackRecordStats(trades, avgR, winRatePercent, targetHitPercent, stoppedPercent)

    private fun dateOrNull(s: String): LocalDate? = runCatching { LocalDate.parse(s) }.getOrNull()
}
