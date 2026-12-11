package com.tradeadvise.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.tradeadvise.app.ui.navigation.TradeAdviseNavApp
import com.tradeadvise.app.ui.theme.TradeAdviseTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            TradeAdviseTheme {
                TradeAdviseNavApp()
            }
        }
    }
}
