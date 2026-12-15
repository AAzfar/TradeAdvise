package com.tradeadvise.app.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.tradeadvise.app.domain.model.DailySuggestion
import com.tradeadvise.app.ui.checklist.ChecklistRoute
import com.tradeadvise.app.ui.journal.JournalRoute
import com.tradeadvise.app.ui.settings.SettingsRoute
import com.tradeadvise.app.ui.util.Formatters
import com.tradeadvise.app.ui.watchlist.WatchlistRoute

enum class TopLevelDestination(val route: String, val label: String, val icon: ImageVector) {
    WATCHLIST("watchlist", "Watchlist", Icons.Default.Home),
    JOURNAL("journal", "Journal", Icons.Default.DateRange),
    RULES("rules", "Checklist Rules", Icons.Default.Settings),
}

/**
 * Checklist gatekeeper route. The suggestion's symbol, Shariah status, dividend and AGM info are
 * passed directly as optional query arguments; with no arguments the screen opens in manual mode.
 */
object ChecklistDestination {
    const val BASE = "checklist"
    const val ARG_SYMBOL = "symbol"
    const val ARG_NAME = "name"
    const val ARG_ASSET_CLASS = "assetClass"
    const val ARG_SHARIAH = "shariah"
    const val ARG_SHARIAH_BASIS = "shariahBasis"
    const val ARG_PAYS_DIVIDEND = "paysDividend"
    const val ARG_DIVIDEND_YIELD = "dividendYield"
    const val ARG_EX_DIVIDEND = "exDividend"
    const val ARG_HAS_AGM = "hasAgm"
    const val ARG_AGM_DATE = "agmDate"
    const val ARG_AGM_STATUS = "agmStatus"
    const val ARG_PRICE = "price"
    const val ARG_SUPPORT = "support"
    const val ARG_RESISTANCE = "resistance"
    const val ARG_SETUP = "setup"
    const val ARG_MY_VENUE = "myVenue"
    const val ARG_ID = "id"
    const val ARG_SETUP_TYPE = "setupType"
    const val ARG_ATR = "atr"
    const val ARG_SMA20 = "sma20"
    const val ARG_SMA50 = "sma50"
    const val ARG_AVG_DAILY_VALUE = "adv"
    const val ARG_AS_OF = "asOf"
    const val ARG_SOURCE = "source"
    /** Sent for crypto that is known not to be listed on a Malaysian exchange. */
    const val VENUE_NONE = "none"

    private val allArgs = listOf(
        ARG_SYMBOL, ARG_NAME, ARG_ASSET_CLASS, ARG_SHARIAH, ARG_SHARIAH_BASIS, ARG_PAYS_DIVIDEND,
        ARG_DIVIDEND_YIELD, ARG_EX_DIVIDEND, ARG_HAS_AGM, ARG_AGM_DATE, ARG_AGM_STATUS,
        ARG_PRICE, ARG_SUPPORT, ARG_RESISTANCE, ARG_SETUP, ARG_MY_VENUE,
        ARG_ID, ARG_SETUP_TYPE, ARG_ATR, ARG_SMA20, ARG_SMA50, ARG_AVG_DAILY_VALUE, ARG_AS_OF, ARG_SOURCE,
    )

    val route: String = BASE + allArgs.joinToString(separator = "&", prefix = "?") { "$it={$it}" }

    val arguments = allArgs.map { name ->
        navArgument(name) {
            type = NavType.StringType
            nullable = true
            defaultValue = null
        }
    }

    fun manual(): String = BASE

    fun forSuggestion(s: DailySuggestion): String {
        val values = linkedMapOf(
            ARG_SYMBOL to s.symbol,
            ARG_NAME to s.name,
            ARG_ASSET_CLASS to s.assetClass.name,
            ARG_SHARIAH to s.shariahStatus.name,
            ARG_SHARIAH_BASIS to s.shariahBasis,
            ARG_PAYS_DIVIDEND to s.paysDividend?.toString(),
            ARG_DIVIDEND_YIELD to s.dividendYieldPercent?.let(Formatters::plain),
            ARG_EX_DIVIDEND to s.exDividendDate,
            ARG_HAS_AGM to s.hasAgm?.toString(),
            ARG_AGM_DATE to s.agmDate,
            ARG_AGM_STATUS to s.agmStatus,
            ARG_PRICE to Formatters.plain(s.referencePrice),
            ARG_SUPPORT to Formatters.plain(s.keySupport),
            ARG_RESISTANCE to Formatters.plain(s.keyResistance),
            ARG_SETUP to "${s.setupType} · ${s.timeframe}",
            ARG_MY_VENUE to if (s.assetClass.isStock) null else (s.malaysiaVenue ?: VENUE_NONE),
            ARG_ID to s.id,
            ARG_SETUP_TYPE to s.setupType,
            ARG_ATR to s.atr?.let(Formatters::plain),
            ARG_SMA20 to s.sma20?.let(Formatters::plain),
            ARG_SMA50 to s.sma50?.let(Formatters::plain),
            ARG_AVG_DAILY_VALUE to s.avgDailyValue?.let(Formatters::plain),
            ARG_AS_OF to s.generatedDate,
            ARG_SOURCE to s.dataSource,
        )
        return BASE + values.entries
            .filter { it.value != null }
            .joinToString(separator = "&", prefix = "?") { "${it.key}=${Uri.encode(it.value)}" }
    }
}

@Composable
fun TradeAdviseNavApp(navController: NavHostController = rememberNavController()) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = TopLevelDestination.entries.any { it.route == currentRoute }

    Scaffold(
        // Child screens own their top bars and status-bar insets.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    TopLevelDestination.entries.forEach { dest ->
                        NavigationBarItem(
                            selected = currentRoute == dest.route,
                            onClick = { navController.navigateTopLevel(dest.route) },
                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                            label = { Text(dest.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = TopLevelDestination.WATCHLIST.route,
            modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
        ) {
            composable(TopLevelDestination.WATCHLIST.route) {
                WatchlistRoute(
                    onRunChecklist = { suggestion -> navController.navigate(ChecklistDestination.forSuggestion(suggestion)) },
                )
            }
            composable(TopLevelDestination.JOURNAL.route) {
                JournalRoute(onNewPlan = { navController.navigate(ChecklistDestination.manual()) })
            }
            composable(TopLevelDestination.RULES.route) {
                SettingsRoute()
            }
            composable(ChecklistDestination.route, arguments = ChecklistDestination.arguments) {
                ChecklistRoute(
                    onBack = { navController.popBackStack() },
                    onPlanLogged = {
                        navController.navigate(TopLevelDestination.JOURNAL.route) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                        }
                    },
                )
            }
        }
    }
}

private fun NavHostController.navigateTopLevel(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
