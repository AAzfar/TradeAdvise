package com.tradeadvise.app.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tradeadvise.app.MainActivity
import com.tradeadvise.app.R
import com.tradeadvise.app.domain.trade.AlertMessage
import com.tradeadvise.app.domain.trade.PlanAlertType
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class Notifier @Inject constructor(@ApplicationContext private val context: Context) {

    fun createChannels() {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_PICKS, "Daily buy setups", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "Morning summary of today's buy setups, after the 08:00 refresh." },
                NotificationChannel(CHANNEL_PLANS, "Plan price alerts", NotificationManager.IMPORTANCE_HIGH)
                    .apply { description = "Entry, stop and target alerts for approved and executed plans." },
            ),
        )
    }

    /** Notifications are allowed for the app (and, on Android 13+, the permission is granted). */
    fun canNotify(): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun showDailyPicks(message: AlertMessage) = show(ID_PICKS, CHANNEL_PICKS, message)

    /** One notification per plan and alert type, so a new alert doesn't hide another plan's. */
    fun showPlanAlert(planId: Long, type: PlanAlertType, message: AlertMessage) =
        show(ID_PLAN_BASE + (planId * PlanAlertType.entries.size + type.ordinal).toInt(), CHANNEL_PLANS, message)

    @SuppressLint("MissingPermission") // Checked by canNotify().
    private fun show(id: Int, channel: String, message: AlertMessage) {
        if (!canNotify()) return
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(message.title)
            .setContentText(message.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(id, notification)
    }

    private companion object {
        const val CHANNEL_PICKS = "daily_picks"
        const val CHANNEL_PLANS = "plan_alerts"
        const val ID_PICKS = 1
        const val ID_PLAN_BASE = 1000
    }
}
