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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.EnergySavingsLeaf
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SolarPower
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.example.R
import com.example.data.local.PeriodGranularity
import com.example.data.local.SolarReadingEntity
import com.example.ui.PlantSnapshot
import com.example.ui.SolarDashboardUiState
import com.example.ui.SyncStatus
import com.example.ui.components.EnergyPeriodHistoryCard
import com.example.ui.components.SolarFormatters
import com.example.ui.components.SolarTrendChartCard
import com.example.ui.theme.HyxiCyan
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.SolarEmerald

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
  modifier: Modifier = Modifier,
) {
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

        item(key = "trend_chart") {
          SolarTrendChartCard(
            intradayPower = uiState.intradayPower,
            isRefreshing = uiState.isRefreshing,
          )
        }

        item(key = "history_header") {
          Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = Icons.Outlined.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
              )
              Text(
                text = stringResource(R.string.history_section_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
              )
            }
            if (uiState.history.isNotEmpty()) {
              Text(
                text = "${uiState.history.size} registros",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }

        if (uiState.history.isEmpty()) {
          item(key = "empty_history") {
            EmptyHistoryCard(
              hasCredentials = uiState.credentials.hasAnyConfigured,
              onOpenSettings = onOpenSettings,
              onRefresh = onRefresh,
            )
          }
        } else {
          items(items = uiState.history, key = { it.id }) { reading ->
            SolarReadingHistoryRow(reading = reading)
          }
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
            color = SolarAmber.copy(alpha = 0.2f),
            shape = CircleShape,
          ) {
            Icon(
              imageVector = Icons.Rounded.WbSunny,
              contentDescription = null,
              tint = SolarAmber,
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
              color = SolarAmber,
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
private fun SolarReadingHistoryRow(reading: SolarReadingEntity) {
  Card(
    modifier = Modifier.fillMaxWidth().testTag("history_item_${reading.id}"),
    shape = MaterialTheme.shapes.medium,
    colors =
      CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
      ),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = SolarFormatters.formatDateTime(reading.timestampMillis),
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text =
            "Hoymiles: ${SolarFormatters.formatKwh(reading.hoymilesEnergyTodayKwh)} · HYXI: ${SolarFormatters.formatKwh(reading.hyxiEnergyTodayKwh)}",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Spacer(modifier = Modifier.width(12.dp))

      Column(horizontalAlignment = Alignment.End) {
        Text(
          text = SolarFormatters.formatKwh(reading.totalEnergyTodayKwh),
          style =
            MaterialTheme.typography.titleMedium.copy(
              fontFamily = MonoFontFamily,
              fontWeight = FontWeight.Bold,
            ),
          color = MaterialTheme.colorScheme.primary,
        )
        Text(
          text = SolarFormatters.formatWatts(reading.totalPowerW),
          style =
            MaterialTheme.typography.labelMedium.copy(
              fontFamily = MonoFontFamily,
            ),
          color = MaterialTheme.colorScheme.secondary,
        )
      }
    }
  }
}

@Composable
private fun EmptyHistoryCard(
  hasCredentials: Boolean,
  onOpenSettings: () -> Unit,
  onRefresh: () -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth().testTag("empty_history_card"),
    shape = MaterialTheme.shapes.large,
    colors =
      CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
      ),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Icon(
        imageVector = Icons.Outlined.EnergySavingsLeaf,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(40.dp),
      )
      Spacer(modifier = Modifier.height(12.dp))
      Text(
        text = stringResource(R.string.empty_history_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Spacer(modifier = Modifier.height(6.dp))
      Text(
        text = stringResource(R.string.empty_history_desc),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(modifier = Modifier.height(16.dp))
      if (!hasCredentials) {
        Button(
          onClick = onOpenSettings,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("empty_open_settings_button"),
        ) {
          Text(text = stringResource(R.string.open_settings_cta))
        }
      } else {
        Button(
          onClick = onRefresh,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("empty_refresh_button"),
        ) {
          Text(text = stringResource(R.string.refresh_cta))
        }
      }
    }
  }
}
