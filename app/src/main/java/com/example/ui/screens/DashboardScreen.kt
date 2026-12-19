package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SolarPower
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ElectricMeter
import androidx.compose.material.icons.rounded.EvStation
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.R
import com.example.data.local.PeriodGranularity
import com.example.data.preferences.InsightsDateRange
import com.example.ui.PlantSnapshot
import com.example.ui.SolarDashboardUiState
import com.example.ui.SyncStatus
import com.example.ui.TuyaMeterSnapshot
import com.example.ui.WallboxSnapshot
import com.example.ui.components.EnergyPeriodHistoryCard
import com.example.ui.components.SolarFormatters
import com.example.ui.components.SolarInsightsSection
import com.example.ui.components.SolarTrendChartCard
import com.example.ui.components.TuyaDailyBalanceCard
import com.example.ui.theme.HyxiCyan
import com.example.ui.theme.LivoltekViolet
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.SolarEmerald
import com.example.ui.theme.TuyaExportTeal
import com.example.ui.theme.TuyaImportOrange
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
  uiState: SolarDashboardUiState,
  onRefresh: () -> Unit,
  onSyncHistoricalPeriods: () -> Unit,
  onSelectPeriodGranularity: (PeriodGranularity) -> Unit,
  onPreviousPeriod: () -> Unit,
  onNextPeriod: () -> Unit,
  onOpenSettings: () -> Unit,
  onSaveInsightsDateRange: (InsightsDateRange) -> Unit,
  onRefreshTuyaRealtime: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val lifecycleOwner = LocalLifecycleOwner.current
  val currentOnRefreshTuyaRealtime by rememberUpdatedState(onRefreshTuyaRealtime)
  LaunchedEffect(lifecycleOwner, uiState.tuya.isConfigured) {
    if (!uiState.tuya.isConfigured) return@LaunchedEffect
    lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      while (true) {
        delay(10_000L)
        currentOnRefreshTuyaRealtime()
      }
    }
  }

  PullToRefreshBox(
    isRefreshing = uiState.isRefreshing,
    onRefresh = onRefresh,
    modifier = modifier.fillMaxSize().testTag("dashboard_pull_to_refresh"),
  ) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
      LazyColumn(
        modifier = Modifier.widthIn(max = 760.dp).fillMaxSize().testTag("dashboard_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        item(key = "header") {
          DashboardHeader(
            isRefreshing = uiState.isRefreshing,
            onRefresh = onRefresh,
            onOpenSettings = onOpenSettings,
          )
        }

        item(key = "status_banner") {
          SyncStatusBanner(
            syncStatus = uiState.syncStatus,
            onOpenSettings = onOpenSettings,
          )
        }

        item(key = "unified_hero") {
          UnifiedSummaryHeroCard(
            totalPowerW = uiState.totalPowerW,
            totalEnergyTodayKwh = uiState.totalEnergyTodayKwh,
            hoymilesEnergyKwh = uiState.hoymiles.energyTodayKwh,
            hyxiEnergyKwh = uiState.hyxi.energyTodayKwh,
          )
        }

        item(key = "plants_grid") {
          PlantsComparisonSection(
            hoymiles = uiState.hoymiles,
            hyxi = uiState.hyxi,
            onOpenSettings = onOpenSettings,
          )
        }

        item(key = "tuya_and_house") {
          Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TuyaMeterCard(
              tuya = uiState.tuya,
              onOpenSettings = onOpenSettings,
              modifier = Modifier.fillMaxWidth().testTag("tuya_meter_card"),
            )
            if (uiState.tuya.isConfigured || uiState.hasTuyaMonthData || uiState.hasTuyaTodayData) {
              HouseConsumptionEnergyCard(
                hasTodayData = uiState.hasTuyaTodayData,
                todayKwh = uiState.houseConsumptionTodayKwh,
                todaySelfConsumptionPct = uiState.selfConsumptionTodayPct,
                hasMonthData = uiState.hasTuyaMonthData,
                monthKwh = uiState.houseConsumptionMonthKwh,
                monthSelfConsumptionPct = uiState.selfConsumptionMonthPct,
                monthDayCount = uiState.houseConsumptionMonthDayCount,
                modifier = Modifier.fillMaxWidth().testTag("house_consumption_card"),
              )
            }
          }
        }

        item(key = "wallbox_card") {
          WallboxAndBalanceSection(
            livoltek = uiState.livoltek,
            solarTodayKwh = uiState.totalEnergyTodayKwh,
            solarMonthKwh = uiState.solarMonthTotalKwh,
            netBalanceTodayKwh = uiState.netBalanceTodayKwh,
            netBalanceMonthKwh = uiState.netBalanceMonthKwh,
            showBalance =
              uiState.credentials.hasAnyConfigured ||
                uiState.totalEnergyTodayKwh > 0.0 ||
                uiState.solarMonthTotalKwh > 0.0 ||
                uiState.livoltek.energyMonthKwh > 0.0,
            onOpenSettings = onOpenSettings,
          )
        }

        item(key = "period_history") {
          EnergyPeriodHistoryCard(
            selectedGranularity = uiState.selectedPeriodGranularity,
            itemsGranularity = uiState.activeItemsGranularity,
            periods = uiState.activePeriods,
            selectedMonthIso = uiState.selectedMonthIso,
            selectedYearIso = uiState.selectedYearIso,
            canSelectPreviousMonth = uiState.canSelectPreviousMonth,
            canSelectNextMonth = uiState.canSelectNextMonth,
            canSelectPreviousYear = uiState.canSelectPreviousYear,
            canSelectNextYear = uiState.canSelectNextYear,
            cloudTotalOverrideKwh = uiState.activeCloudTotalOverrideKwh,
            isSyncingHistory = uiState.isSyncingHistory,
            historySyncMessage = uiState.historySyncMessage,
            lastSyncMillis = uiState.lastHistoryBackfillMillis,
            hasConfiguredPlant = uiState.credentials.hasAnyConfigured,
            onSelectGranularity = onSelectPeriodGranularity,
            onPreviousPeriod = onPreviousPeriod,
            onNextPeriod = onNextPeriod,
            onSyncHistory = onSyncHistoricalPeriods,
          )
        }

        if (
          uiState.tuya.isConfigured ||
            uiState.dailyPeriods.any {
              it.tuyaAvailable || it.tuyaImportKwh > 0.0001 || it.tuyaExportKwh > 0.0001
            }
        ) {
          item(key = "tuya_daily_balance") {
            TuyaDailyBalanceCard(dailyPeriods = uiState.dailyPeriods)
          }
        }

        item(key = "trend_chart") {
          SolarTrendChartCard(
            intradayPower = uiState.intradayPower,
            isRefreshing = uiState.isRefreshing,
          )
        }

        item(key = "insights_section") {
          SolarInsightsSection(
            dailyPeriods = uiState.dailyPeriods,
            monthlyPeriods = uiState.monthlyPeriods,
            yearlyPeriods = uiState.yearlyPeriods,
            insightsDateRange = uiState.insightsDateRange,
            hasCredentials = uiState.credentials.hasAnyConfigured,
            onOpenSettings = onOpenSettings,
            onSyncHistory = onSyncHistoricalPeriods,
            onSaveInsightsDateRange = onSaveInsightsDateRange,
          )
        }

        item(key = "bottom_spacer") {
          Spacer(modifier = Modifier.height(12.dp))
        }
      }
    }
  }
}

@Composable
private fun DashboardHeader(
  isRefreshing: Boolean,
  onRefresh: () -> Unit,
  onOpenSettings: () -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = stringResource(R.string.dashboard_title),
        style = MaterialTheme.typography.headlineMedium,
        color = MaterialTheme.colorScheme.onBackground,
      )
      Text(
        text = stringResource(R.string.dashboard_subtitle),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      FilledTonalIconButton(
        onClick = onRefresh,
        enabled = !isRefreshing,
        modifier = Modifier.minimumInteractiveComponentSize().testTag("refresh_button"),
      ) {
        if (isRefreshing) {
          CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
          )
        } else {
          Icon(
            imageVector = Icons.Rounded.Refresh,
            contentDescription = stringResource(R.string.cd_refresh_icon),
          )
        }
      }

      FilledTonalIconButton(
        onClick = onOpenSettings,
        modifier = Modifier.minimumInteractiveComponentSize().testTag("header_settings_button"),
      ) {
        Icon(
          imageVector = Icons.Outlined.Settings,
          contentDescription = stringResource(R.string.cd_settings_icon),
        )
      }
    }
  }
}

@Composable
private fun SyncStatusBanner(
  syncStatus: SyncStatus,
  onOpenSettings: () -> Unit,
) {
  val containerColor: Color
  val contentColor: Color
  val text: String
  val showSettingsAction: Boolean

  when (syncStatus) {
    SyncStatus.Loading -> {
      containerColor = MaterialTheme.colorScheme.secondaryContainer
      contentColor = MaterialTheme.colorScheme.onSecondaryContainer
      text = stringResource(R.string.status_syncing)
      showSettingsAction = false
    }
    is SyncStatus.Online -> {
      containerColor = MaterialTheme.colorScheme.tertiaryContainer
      contentColor = MaterialTheme.colorScheme.onTertiaryContainer
      text =
        "${stringResource(R.string.status_online)} · ${SolarFormatters.formatTimeOnly(syncStatus.lastUpdatedMillis)}"
      showSettingsAction = false
    }
    is SyncStatus.PartialOrOfflineError -> {
      containerColor = MaterialTheme.colorScheme.errorContainer
      contentColor = MaterialTheme.colorScheme.onErrorContainer
      val prefix =
        if (syncStatus.hasCachedData) stringResource(R.string.status_offline_cache)
        else "Falha na consulta"
      text = "$prefix\n${syncStatus.message}"
      showSettingsAction = false
    }
    SyncStatus.NotConfigured -> {
      containerColor = MaterialTheme.colorScheme.primaryContainer
      contentColor = MaterialTheme.colorScheme.onPrimaryContainer
      text = stringResource(R.string.status_not_configured)
      showSettingsAction = true
    }
    SyncStatus.Idle -> {
      containerColor = MaterialTheme.colorScheme.surfaceContainer
      contentColor = MaterialTheme.colorScheme.onSurfaceVariant
      text = "Puxe para baixo para atualizar suas usinas."
      showSettingsAction = false
    }
  }

  val diagnosticDetails = (syncStatus as? SyncStatus.PartialOrOfflineError)?.diagnosticDetails
  var showDiagnostic by remember { mutableStateOf(false) }

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = containerColor,
    contentColor = contentColor,
    modifier = Modifier.fillMaxWidth().testTag("sync_status_banner"),
  ) {
    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        when (syncStatus) {
          SyncStatus.Loading ->
            CircularProgressIndicator(
              modifier = Modifier.size(16.dp),
              strokeWidth = 2.dp,
              color = contentColor,
            )
          is SyncStatus.Online ->
            Icon(
              imageVector = Icons.Rounded.CheckCircle,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
          is SyncStatus.PartialOrOfflineError ->
            Icon(
              imageVector = Icons.Outlined.CloudOff,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
          else ->
            Icon(
              imageVector = Icons.Outlined.SolarPower,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
        }

        Text(
          text = text,
          style = MaterialTheme.typography.bodyMedium,
          modifier = Modifier.weight(1f),
        )

        AnimatedVisibility(visible = showSettingsAction) {
          OutlinedButton(
            onClick = onOpenSettings,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("banner_settings_cta"),
          ) {
            Text(text = "Configurar")
          }
        }
      }

      if (!diagnosticDetails.isNullOrBlank()) {
        TextButton(
          onClick = { showDiagnostic = !showDiagnostic },
          modifier = Modifier.minimumInteractiveComponentSize().testTag("toggle_diagnostic_button"),
        ) {
          Text(
            text = if (showDiagnostic) "Ocultar diagnóstico" else "Ver diagnóstico da API",
            color = contentColor,
          )
        }
        AnimatedVisibility(visible = showDiagnostic) {
          Surface(
            color = Color.Black.copy(alpha = 0.25f),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
          ) {
            Text(
              text = diagnosticDetails,
              style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
              color = contentColor,
              modifier = Modifier.padding(10.dp).testTag("diagnostic_details_text"),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun UnifiedSummaryHeroCard(
  totalPowerW: Double,
  totalEnergyTodayKwh: Double,
  hoymilesEnergyKwh: Double,
  hyxiEnergyKwh: Double,
) {
  Card(
    modifier = Modifier.fillMaxWidth().testTag("unified_summary_card"),
    shape = MaterialTheme.shapes.large,
    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
  ) {
    Box(modifier = Modifier.fillMaxWidth()) {
      Image(
        painter = painterResource(id = R.drawable.img_solar_hero),
        contentDescription = stringResource(R.string.cd_solar_banner),
        contentScale = ContentScale.Crop,
        modifier = Modifier.matchParentSize(),
      )

      Box(
        modifier =
          Modifier.matchParentSize()
            .background(
              Brush.horizontalGradient(
                colors =
                  listOf(
                    Color(0xF0070D1E),
                    Color(0xD90A1329),
                    Color(0xA60B1530),
                  ),
              ),
            ),
      )

      Column(modifier = Modifier.padding(20.dp)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Surface(
            color = Color.White.copy(alpha = 0.16f),
            shape = CircleShape,
          ) {
            Icon(
              imageVector = Icons.Rounded.WbSunny,
              contentDescription = null,
              tint = Color.White,
              modifier = Modifier.padding(6.dp).size(18.dp),
            )
          }
          Text(
            text = stringResource(R.string.unified_summary_title),
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
          )
        }

        Spacer(modifier = Modifier.height(18.dp))

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = stringResource(R.string.current_power_label),
              style = MaterialTheme.typography.labelMedium,
              color = Color(0xFFCBD5E1),
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = SolarFormatters.formatWatts(totalPowerW),
              style =
                MaterialTheme.typography.headlineMedium.copy(
                  fontFamily = MonoFontFamily,
                  fontWeight = FontWeight.Bold,
                ),
              color = Color.White,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }

          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = stringResource(R.string.today_energy_label),
              style = MaterialTheme.typography.labelMedium,
              color = Color(0xFFCBD5E1),
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = SolarFormatters.formatKwh(totalEnergyTodayKwh),
              style =
                MaterialTheme.typography.headlineMedium.copy(
                  fontFamily = MonoFontFamily,
                  fontWeight = FontWeight.Bold,
                ),
              color = Color.White,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        Spacer(modifier = Modifier.height(16.dp))

        val sumKwh = (hoymilesEnergyKwh + hyxiEnergyKwh).coerceAtLeast(0.0)
        val hoymilesRatio =
          if (sumKwh > 0.001) (hoymilesEnergyKwh / sumKwh).toFloat().coerceIn(0f, 1f) else 0.5f

        LinearProgressIndicator(
          progress = { hoymilesRatio },
          modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
          color = SolarAmber,
          trackColor = HyxiCyan.copy(alpha = 0.85f),
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = "Hoymiles ${(hoymilesRatio * 100).toInt()}%",
            style = MaterialTheme.typography.labelMedium,
            color = SolarAmber,
          )
          Text(
            text = "HYXI ${100 - (hoymilesRatio * 100).toInt()}%",
            style = MaterialTheme.typography.labelMedium,
            color = HyxiCyan,
          )
        }
      }
    }
  }
}

@Composable
private fun PlantsComparisonSection(
  hoymiles: PlantSnapshot,
  hyxi: PlantSnapshot,
  onOpenSettings: () -> Unit,
) {
  BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
    val twoColumns = maxWidth >= 460.dp
    if (twoColumns) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        PlantMetricCard(
          title = stringResource(R.string.hoymiles_title),
          subtitle = stringResource(R.string.hoymiles_subtitle),
          accentColor = SolarAmber,
          snapshot = hoymiles,
          onOpenSettings = onOpenSettings,
          modifier = Modifier.weight(1f).testTag("hoymiles_plant_card"),
        )
        PlantMetricCard(
          title = stringResource(R.string.hyxi_title),
          subtitle = stringResource(R.string.hyxi_subtitle),
          accentColor = HyxiCyan,
          snapshot = hyxi,
          onOpenSettings = onOpenSettings,
          modifier = Modifier.weight(1f).testTag("hyxi_plant_card"),
        )
      }
    } else {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PlantMetricCard(
          title = stringResource(R.string.hoymiles_title),
          subtitle = stringResource(R.string.hoymiles_subtitle),
          accentColor = SolarAmber,
          snapshot = hoymiles,
          onOpenSettings = onOpenSettings,
          modifier = Modifier.fillMaxWidth().testTag("hoymiles_plant_card"),
        )
        PlantMetricCard(
          title = stringResource(R.string.hyxi_title),
          subtitle = stringResource(R.string.hyxi_subtitle),
          accentColor = HyxiCyan,
          snapshot = hyxi,
          onOpenSettings = onOpenSettings,
          modifier = Modifier.fillMaxWidth().testTag("hyxi_plant_card"),
        )
      }
    }
  }
}

@Composable
private fun PlantMetricCard(
  title: String,
  subtitle: String,
  accentColor: Color,
  snapshot: PlantSnapshot,
  onOpenSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Card(
    modifier = modifier,
    shape = MaterialTheme.shapes.medium,
    colors =
      CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
      ),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Box(
            modifier =
              Modifier.size(10.dp)
                .clip(CircleShape)
                .background(
                  when {
                    !snapshot.isConfigured -> MaterialTheme.colorScheme.outline
                    snapshot.errorMessage != null -> MaterialTheme.colorScheme.error
                    snapshot.isAvailable -> SolarEmerald
                    else -> accentColor
                  },
                ),
          )
          Column {
            Text(
              text = title,
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = snapshot.statusLabel ?: subtitle,
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        Icon(
          imageVector = Icons.Rounded.Bolt,
          contentDescription = null,
          tint = accentColor,
        )
      }

      Spacer(modifier = Modifier.height(14.dp))

      if (!snapshot.isConfigured) {
        Text(
          text = "Não configurado",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
          onClick = onOpenSettings,
          modifier = Modifier.minimumInteractiveComponentSize(),
        ) {
          Text("Adicionar credenciais")
        }
      } else {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column {
            Text(
              text = "Potência",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = SolarFormatters.formatWatts(snapshot.powerW),
              style =
                MaterialTheme.typography.titleLarge.copy(
                  fontFamily = MonoFontFamily,
                  fontWeight = FontWeight.Bold,
                ),
              color = accentColor,
            )
          }

          Column(horizontalAlignment = Alignment.End) {
            Text(
              text = "Hoje",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = SolarFormatters.formatKwh(snapshot.energyTodayKwh),
              style =
                MaterialTheme.typography.titleLarge.copy(
                  fontFamily = MonoFontFamily,
                  fontWeight = FontWeight.Bold,
                ),
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }

        if (snapshot.errorMessage != null) {
          Spacer(modifier = Modifier.height(8.dp))
          Text(
            text = snapshot.errorMessage,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.error,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}

@Composable
private fun WallboxAndBalanceSection(
  livoltek: WallboxSnapshot,
  solarTodayKwh: Double,
  solarMonthKwh: Double,
  netBalanceTodayKwh: Double,
  netBalanceMonthKwh: Double,
  showBalance: Boolean,
  onOpenSettings: () -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    WallboxMetricCard(
      livoltek = livoltek,
      onOpenSettings = onOpenSettings,
      modifier = Modifier.fillMaxWidth().testTag("livoltek_wallbox_card"),
    )
    if (showBalance) {
      NetBalanceCard(
        solarTodayKwh = solarTodayKwh,
        evTodayKwh = livoltek.energyTodayKwh,
        solarMonthKwh = solarMonthKwh,
        evMonthKwh = livoltek.energyMonthKwh,
        netTodayKwh = netBalanceTodayKwh,
        netMonthKwh = netBalanceMonthKwh,
        modifier = Modifier.fillMaxWidth().testTag("net_balance_card"),
      )
    }
  }
}

@Composable
private fun WallboxMetricCard(
  livoltek: WallboxSnapshot,
  onOpenSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Card(
    modifier = modifier,
    shape = MaterialTheme.shapes.medium,
    colors =
      CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
      ),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Box(
            modifier =
              Modifier.size(10.dp)
                .clip(CircleShape)
                .background(
                  when {
                    !livoltek.isConfigured -> MaterialTheme.colorScheme.outline
                    livoltek.errorMessage != null -> MaterialTheme.colorScheme.error
                    livoltek.isAvailable -> SolarEmerald
                    else -> LivoltekViolet
                  },
                ),
          )
          Column {
            Text(
              text = stringResource(R.string.wallbox_card_title),
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = stringResource(R.string.wallbox_card_subtitle),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        Icon(
          imageVector = Icons.Rounded.EvStation,
          contentDescription = null,
          tint = LivoltekViolet,
        )
      }

      Spacer(modifier = Modifier.height(14.dp))

      if (!livoltek.isConfigured) {
        Text(
          text = "Não configurado",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
          onClick = onOpenSettings,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("livoltek_settings_cta"),
        ) {
          Text("Adicionar credenciais")
        }
      } else {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Hoje",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = SolarFormatters.formatKwh(livoltek.energyTodayKwh),
              style =
                MaterialTheme.typography.titleLarge.copy(
                  fontFamily = MonoFontFamily,
                  fontWeight = FontWeight.Bold,
                ),
              color = LivoltekViolet,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            val todaySessionsLabel =
              formatSessionsAndHours(livoltek.chargesToday, livoltek.hoursToday)
            Text(
              text = todaySessionsLabel,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }

          Column(horizontalAlignment = Alignment.End, modifier = Modifier.weight(1f)) {
            Text(
              text = "Mês atual",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = SolarFormatters.formatKwh(livoltek.energyMonthKwh),
              style =
                MaterialTheme.typography.titleLarge.copy(
                  fontFamily = MonoFontFamily,
                  fontWeight = FontWeight.Bold,
                ),
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            val monthSessionsLabel =
              formatSessionsAndHours(livoltek.chargesMonth, livoltek.hoursMonth)
            Text(
              text = monthSessionsLabel,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        if (livoltek.errorMessage != null) {
          Spacer(modifier = Modifier.height(8.dp))
          Text(
            text = livoltek.errorMessage,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.error,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}

@Composable
private fun NetBalanceCard(
  solarTodayKwh: Double,
  evTodayKwh: Double,
  solarMonthKwh: Double,
  evMonthKwh: Double,
  netTodayKwh: Double,
  netMonthKwh: Double,
  modifier: Modifier = Modifier,
) {
  val todayColor = if (netTodayKwh >= -0.004) SolarEmerald else MaterialTheme.colorScheme.error
  val monthColor = if (netMonthKwh >= -0.004) SolarEmerald else MaterialTheme.colorScheme.error

  Card(
    modifier = modifier,
    shape = MaterialTheme.shapes.medium,
    colors =
      CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
      ),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.net_balance_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = stringResource(R.string.net_balance_subtitle),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Icon(
          imageVector = Icons.Rounded.Balance,
          contentDescription = null,
          tint = monthColor,
        )
      }

      Spacer(modifier = Modifier.height(12.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Surface(
          color = MaterialTheme.colorScheme.surfaceContainer,
          shape = MaterialTheme.shapes.small,
          modifier = Modifier.weight(1f),
        ) {
          Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
              text = "Hoje",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = SolarFormatters.formatSignedKwh(netTodayKwh),
              style =
                MaterialTheme.typography.titleMedium.copy(
                  fontFamily = MonoFontFamily,
                  fontWeight = FontWeight.Bold,
                ),
              color = todayColor,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = "Solar ${SolarFormatters.formatKwh(solarTodayKwh)} − EV ${SolarFormatters.formatKwh(evTodayKwh)}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        Surface(
          color = MaterialTheme.colorScheme.surfaceContainer,
          shape = MaterialTheme.shapes.small,
          modifier = Modifier.weight(1f),
        ) {
          Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
              text = "Mês atual",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = SolarFormatters.formatSignedKwh(netMonthKwh),
              style =
                MaterialTheme.typography.titleMedium.copy(
                  fontFamily = MonoFontFamily,
                  fontWeight = FontWeight.Bold,
                ),
              color = monthColor,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = "Solar ${SolarFormatters.formatKwh(solarMonthKwh)} − EV ${SolarFormatters.formatKwh(evMonthKwh)}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun HouseConsumptionEnergyCard(
  hasTodayData: Boolean,
  todayKwh: Double,
  todaySelfConsumptionPct: Int?,
  hasMonthData: Boolean,
  monthKwh: Double,
  monthSelfConsumptionPct: Int?,
  monthDayCount: Int,
  modifier: Modifier = Modifier,
) {
  val monthLabel =
    when {
      monthDayCount == 1 -> "Mês (1 dia)"
      monthDayCount > 1 -> "Mês ($monthDayCount dias)"
      else -> "Mês atual"
    }

  Card(
    modifier = modifier,
    shape = MaterialTheme.shapes.medium,
    colors =
      CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
      ),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.house_consumption_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = stringResource(R.string.house_consumption_subtitle),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Icon(
          imageVector = Icons.Rounded.Home,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
        )
      }

      Spacer(modifier = Modifier.height(12.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        HouseConsumptionPeriodTile(
          label = "Hoje",
          hasData = hasTodayData,
          consumptionKwh = todayKwh,
          selfConsumptionPct = todaySelfConsumptionPct,
          emptyHint = "Aguardando Tuya",
          modifier = Modifier.weight(1f),
        )
        HouseConsumptionPeriodTile(
          label = monthLabel,
          hasData = hasMonthData,
          consumptionKwh = monthKwh,
          selfConsumptionPct = monthSelfConsumptionPct,
          emptyHint = "Sem logs no mês",
          modifier = Modifier.weight(1f),
        )
      }
    }
  }
}

@Composable
private fun HouseConsumptionPeriodTile(
  label: String,
  hasData: Boolean,
  consumptionKwh: Double,
  selfConsumptionPct: Int?,
  emptyHint: String,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceContainer,
    shape = MaterialTheme.shapes.small,
    modifier = modifier,
  ) {
    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = if (hasData) SolarFormatters.formatKwh(consumptionKwh) else "—",
        style =
          MaterialTheme.typography.titleMedium.copy(
            fontFamily = MonoFontFamily,
            fontWeight = FontWeight.Bold,
          ),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      if (!hasData) {
        Text(
          text = emptyHint,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      } else if (selfConsumptionPct != null) {
        Spacer(modifier = Modifier.height(6.dp))
        LinearProgressIndicator(
          progress = { (selfConsumptionPct / 100f).coerceIn(0f, 1f) },
          modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
          color = SolarEmerald,
          trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = "Autoconsumo $selfConsumptionPct%",
          style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
          color = SolarEmerald,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      } else {
        Text(
          text = "Sem geração solar",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
private fun TuyaMeterCard(
  tuya: TuyaMeterSnapshot,
  onOpenSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val realtime = tuya.realtime
  val powerW = realtime?.totalPowerWatts ?: 0.0
  val isInjecting = powerW < -1.0
  val liveColor =
    when {
      realtime == null -> MaterialTheme.colorScheme.onSurfaceVariant
      isInjecting -> TuyaExportTeal
      powerW > 1.0 -> TuyaImportOrange
      else -> SolarEmerald
    }
  val liveBadgeText =
    when {
      realtime == null -> "Sem leitura ao vivo"
      isInjecting -> "Injetando ${SolarFormatters.formatWatts(kotlin.math.abs(powerW))}"
      powerW > 1.0 -> "Importando ${SolarFormatters.formatWatts(powerW)}"
      else -> "Equilíbrio (0 W)"
    }

  Card(
    modifier = modifier,
    shape = MaterialTheme.shapes.medium,
    colors =
      CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
      ),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f),
        ) {
          Box(
            modifier =
              Modifier.size(10.dp)
                .clip(CircleShape)
                .background(
                  when {
                    !tuya.isConfigured -> MaterialTheme.colorScheme.outline
                    tuya.errorMessage != null -> MaterialTheme.colorScheme.error
                    tuya.isAvailable -> SolarEmerald
                    else -> TuyaImportOrange
                  },
                ),
          )
          Column {
            Text(
              text = stringResource(R.string.tuya_card_title),
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = stringResource(R.string.tuya_card_subtitle),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        Icon(
          imageVector = Icons.Rounded.ElectricMeter,
          contentDescription = null,
          tint = TuyaImportOrange,
        )
      }

      Spacer(modifier = Modifier.height(12.dp))

      if (!tuya.isConfigured) {
        Text(
          text = "Não configurado",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
          onClick = onOpenSettings,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("tuya_settings_cta"),
        ) {
          Text("Adicionar credenciais")
        }
      } else {
        Surface(
          color = liveColor.copy(alpha = 0.14f),
          shape = MaterialTheme.shapes.small,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = liveBadgeText,
                style =
                  MaterialTheme.typography.titleSmall.copy(
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.Bold,
                  ),
                color = liveColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
              ) {
                Box(
                  modifier =
                    Modifier.size(6.dp)
                      .clip(CircleShape)
                      .background(if (realtime != null) SolarEmerald else liveColor.copy(alpha = 0.6f)),
                )
                val timeSuffix =
                  if (realtime != null && realtime.updatedAtMillis > 0L) {
                    " · ${SolarFormatters.formatTimeOnly(realtime.updatedAtMillis)}"
                  } else {
                    ""
                  }
                Text(
                  text = "${stringResource(R.string.tuya_live_badge)}$timeSuffix",
                  style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                )
              }
            }
            if (realtime != null) {
              Text(
                text = SolarFormatters.formatVolts(realtime.voltageVolts),
                style =
                  MaterialTheme.typography.titleSmall.copy(
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                  ),
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }

        if (realtime != null) {
          Spacer(modifier = Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Surface(
              color = MaterialTheme.colorScheme.surfaceContainer,
              shape = MaterialTheme.shapes.small,
              modifier = Modifier.weight(1f),
            ) {
              Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(
                  text = "Fase A",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = SolarFormatters.formatWatts(realtime.phaseAPowerWatts),
                  style =
                    MaterialTheme.typography.labelLarge.copy(
                      fontFamily = MonoFontFamily,
                      fontWeight = FontWeight.SemiBold,
                    ),
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = SolarFormatters.formatAmps(realtime.phaseACurrentAmps),
                  style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            Surface(
              color = MaterialTheme.colorScheme.surfaceContainer,
              shape = MaterialTheme.shapes.small,
              modifier = Modifier.weight(1f),
            ) {
              Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(
                  text = "Fase B",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = SolarFormatters.formatWatts(realtime.phaseBPowerWatts),
                  style =
                    MaterialTheme.typography.labelLarge.copy(
                      fontFamily = MonoFontFamily,
                      fontWeight = FontWeight.SemiBold,
                    ),
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = SolarFormatters.formatAmps(realtime.phaseBCurrentAmps),
                  style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Importado hoje",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = SolarFormatters.formatKwh(tuya.importTodayKwh),
              style =
                MaterialTheme.typography.titleMedium.copy(
                  fontFamily = MonoFontFamily,
                  fontWeight = FontWeight.Bold,
                ),
              color = TuyaImportOrange,
            )
            Text(
              text = "Mês: ${SolarFormatters.formatKwh(tuya.importMonthKwh)}",
              style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Column(horizontalAlignment = Alignment.End, modifier = Modifier.weight(1f)) {
            Text(
              text = "Injetado hoje",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = SolarFormatters.formatKwh(tuya.exportTodayKwh),
              style =
                MaterialTheme.typography.titleMedium.copy(
                  fontFamily = MonoFontFamily,
                  fontWeight = FontWeight.Bold,
                ),
              color = TuyaExportTeal,
            )
            Text(
              text = "Mês: ${SolarFormatters.formatKwh(tuya.exportMonthKwh)}",
              style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        if (tuya.errorMessage != null) {
          Spacer(modifier = Modifier.height(8.dp))
          Text(
            text = tuya.errorMessage,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.error,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}

private fun formatSessionsAndHours(charges: Int, hours: Double): String {
  val sessionText = if (charges == 1) "1 recarga" else "$charges recargas"
  return if (hours > 0.01) "$sessionText · ${SolarFormatters.formatHours(hours)}" else sessionText
}
