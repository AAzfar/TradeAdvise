package com.tradeadvise.app.notifications

import android.content.Context
import com.tradeadvise.app.domain.trade.PlanAlertState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Alert switches and per-plan alert state. Kept in SharedPreferences rather than Room so alerts need
 * no database migration; losing this state only means an alert might be sent again.
 */
@Singleton
class AlertPreferences @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("alerts", Context.MODE_PRIVATE)

    private val _morningDigest = MutableStateFlow(prefs.getBoolean(KEY_MORNING, true))
    val morningDigest: StateFlow<Boolean> = _morningDigest.asStateFlow()

    private val _planAlerts = MutableStateFlow(prefs.getBoolean(KEY_PLANS, true))
    val planAlerts: StateFlow<Boolean> = _planAlerts.asStateFlow()

    fun setMorningDigest(on: Boolean) {
        prefs.edit().putBoolean(KEY_MORNING, on).apply()
        _morningDigest.value = on
    }

    fun setPlanAlerts(on: Boolean) {
        prefs.edit().putBoolean(KEY_PLANS, on).apply()
        _planAlerts.value = on
    }

    /** True the first time it's called; used to ask for the notification permission once. */
    fun firstPermissionAsk(): Boolean {
        if (prefs.getBoolean(KEY_ASKED, false)) return false
        prefs.edit().putBoolean(KEY_ASKED, true).apply()
        return true
    }

    fun planState(planId: Long): PlanAlertState = PlanAlertState(
        lastPrice = prefs.getString(lastKey(planId), null)?.toDoubleOrNull(),
        fired = prefs.getStringSet(firedKey(planId), emptySet()).orEmpty().toSet(),
    )

    fun savePlanState(planId: Long, state: PlanAlertState) {
        prefs.edit()
            .putString(lastKey(planId), state.lastPrice?.toString())
            .putStringSet(firedKey(planId), state.fired)
            .apply()
    }

    /** Drops the state of plans that are deleted or no longer active. */
    fun retainPlans(activeIds: Set<Long>) {
        val stale = prefs.all.keys
            .filter { it.startsWith(PLAN_PREFIX) }
            .filter { key -> key.removePrefix(PLAN_PREFIX).substringBefore('.').toLongOrNull() !in activeIds }
        if (stale.isEmpty()) return
        prefs.edit().apply { stale.forEach { remove(it) } }.apply()
    }

    private fun lastKey(id: Long) = "$PLAN_PREFIX$id.last"
    private fun firedKey(id: Long) = "$PLAN_PREFIX$id.fired"

    private companion object {
        const val KEY_MORNING = "morning_digest"
        const val KEY_PLANS = "plan_alerts"
        const val KEY_ASKED = "asked_notification_permission"
        const val PLAN_PREFIX = "plan."
    }
}
