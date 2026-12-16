package com.tradeadvise.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.tradeadvise.app.notifications.AlertPreferences
import com.tradeadvise.app.notifications.Notifier
import com.tradeadvise.app.ui.navigation.TradeAdviseNavApp
import com.tradeadvise.app.ui.theme.TradeAdviseTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var alertPreferences: AlertPreferences
    @Inject lateinit var notifier: Notifier

    // The answer is read back through Notifier.canNotify(); nothing to do here.
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Ask once, on first launch. Afterwards the alert settings on the watchlist offer it again.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifier.canNotify() && alertPreferences.firstPermissionAsk()) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            TradeAdviseTheme {
                TradeAdviseNavApp()
            }
        }
    }
}
