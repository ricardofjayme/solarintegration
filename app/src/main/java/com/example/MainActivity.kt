package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.local.AppDatabase
import com.example.data.preferences.EncryptedCredentialsStorage
import com.example.data.remote.NetworkClients
import com.example.data.repository.SolarRepository
import com.example.ui.SolarViewModel
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.SolarSyncTheme
import kotlinx.serialization.Serializable

@Serializable data object DashboardRoute

@Serializable data object SettingsRoute

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()

    val database = AppDatabase.getInstance(applicationContext)
    val credentialsStorage = EncryptedCredentialsStorage(applicationContext)
    val networkClients = NetworkClients()
    val repository =
      SolarRepository(
        readingDao = database.solarReadingDao(),
        energyPeriodDao = database.energyPeriodDao(),
        dailyHistoryDao = database.dailyHistoryDao(),
        credentialsStore = credentialsStorage,
        networkClients = networkClients,
      )

    setContent {
      SolarSyncTheme {
        val viewModel: SolarViewModel =
          viewModel(factory = SolarViewModel.provideFactory(repository))
        SolarSyncApp(viewModel = viewModel)
      }
    }
  }
}

@Composable
fun SolarSyncApp(viewModel: SolarViewModel) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val navController = rememberNavController()
  val backStackEntry by navController.currentBackStackEntryAsState()
  val currentDestination = backStackEntry?.destination

  val isDashboardSelected = currentDestination?.hasRoute<DashboardRoute>() ?: true
  val isSettingsSelected = currentDestination?.hasRoute<SettingsRoute>() ?: false

  val navigateToTab: (Any) -> Unit = { route ->
    navController.navigate(route) {
      popUpTo(navController.graph.findStartDestination().id) { saveState = true }
      launchSingleTop = true
      restoreState = true
    }
  }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useNavigationRail = maxWidth >= 600.dp

    Scaffold(
      modifier = Modifier.fillMaxSize(),
      contentWindowInsets = WindowInsets.systemBars,
      bottomBar = {
        if (!useNavigationRail) {
          NavigationBar {
            NavigationBarItem(
              selected = isDashboardSelected,
              onClick = { navigateToTab(DashboardRoute) },
              icon = {
                Icon(
                  imageVector =
                    if (isDashboardSelected) Icons.Filled.WbSunny else Icons.Outlined.WbSunny,
                  contentDescription = null,
                )
              },
              label = { Text(stringResource(R.string.nav_dashboard)) },
              modifier = Modifier.testTag("nav_dashboard_item"),
            )
            NavigationBarItem(
              selected = isSettingsSelected,
              onClick = { navigateToTab(SettingsRoute) },
              icon = {
                Icon(
                  imageVector =
                    if (isSettingsSelected) Icons.Filled.Settings else Icons.Outlined.Settings,
                  contentDescription = null,
                )
              },
              label = { Text(stringResource(R.string.nav_settings)) },
              modifier = Modifier.testTag("nav_settings_item"),
            )
          }
        }
      },
    ) { innerPadding ->
      Row(
        modifier =
          Modifier.fillMaxSize()
            .padding(innerPadding)
            .consumeWindowInsets(innerPadding),
      ) {
        if (useNavigationRail) {
          NavigationRail(modifier = Modifier.fillMaxHeight()) {
            NavigationRailItem(
              selected = isDashboardSelected,
              onClick = { navigateToTab(DashboardRoute) },
              icon = {
                Icon(
                  imageVector =
                    if (isDashboardSelected) Icons.Filled.WbSunny else Icons.Outlined.WbSunny,
                  contentDescription = null,
                )
              },
              label = { Text(stringResource(R.string.nav_dashboard)) },
              modifier = Modifier.testTag("rail_dashboard_item"),
            )
            NavigationRailItem(
              selected = isSettingsSelected,
              onClick = { navigateToTab(SettingsRoute) },
              icon = {
                Icon(
                  imageVector =
                    if (isSettingsSelected) Icons.Filled.Settings else Icons.Outlined.Settings,
                  contentDescription = null,
                )
              },
              label = { Text(stringResource(R.string.nav_settings)) },
              modifier = Modifier.testTag("rail_settings_item"),
            )
          }
        }

        NavHost(
          navController = navController,
          startDestination = DashboardRoute,
          modifier = Modifier.weight(1f).fillMaxHeight(),
        ) {
          composable<DashboardRoute> {
            DashboardScreen(
              uiState = uiState,
              onRefresh = { viewModel.refresh() },
              onSyncHistoricalPeriods = { viewModel.syncHistoricalPeriods() },
              onSelectPeriodGranularity = { granularity ->
                viewModel.selectPeriodGranularity(granularity)
              },
              onPreviousPeriod = {
                when (uiState.selectedPeriodGranularity) {
                  com.example.data.local.PeriodGranularity.DAY,
                  com.example.data.local.PeriodGranularity.MONTH -> viewModel.shiftSelectedMonth(-1)
                  com.example.data.local.PeriodGranularity.YEAR -> viewModel.shiftSelectedYear(-1)
                }
              },
              onNextPeriod = {
                when (uiState.selectedPeriodGranularity) {
                  com.example.data.local.PeriodGranularity.DAY,
                  com.example.data.local.PeriodGranularity.MONTH -> viewModel.shiftSelectedMonth(1)
                  com.example.data.local.PeriodGranularity.YEAR -> viewModel.shiftSelectedYear(1)
                }
              },
              onOpenSettings = { navigateToTab(SettingsRoute) },
              onSaveInsightsDateRange = { range -> viewModel.saveInsightsDateRange(range) },
              onRefreshTuyaRealtime = { viewModel.refreshTuyaRealtime() },
            )
          }
          composable<SettingsRoute> {
            SettingsScreen(
              credentials = uiState.credentials,
              hasBuildConfigSecrets = uiState.hasBuildConfigSecrets,
              historyBackfillProgress = uiState.historyBackfillProgress,
              onSaveCredentials = { updated -> viewModel.saveCredentials(updated) },
              onLoadSecrets = { viewModel.loadFromBuildConfigSecrets() },
              onStartInitialBackfill = { viewModel.runInitialHistoricalBackfill() },
              onClearHistory = { viewModel.clearHistory() },
              onNavigateBack = { navigateToTab(DashboardRoute) },
              showBackButton = !useNavigationRail,
            )
          }
        }
      }
    }
  }
}
