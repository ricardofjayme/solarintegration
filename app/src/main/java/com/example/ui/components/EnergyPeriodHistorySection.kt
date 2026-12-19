package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.EnergyPeriodEntity
import com.example.data.local.PeriodGranularity
import com.example.ui.theme.HyxiCyan
import com.example.ui.theme.LivoltekViolet
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.SolarEmerald

private val DISPLAY_GRANULARITIES = listOf(PeriodGranularity.DAY, PeriodGranularity.YEAR)

internal fun buildXAxisTickIndices(itemCount: Int): List<Int> {
  if (itemCount <= 0) return emptyList()
  if (itemCount <= 4) return (0 until itemCount).toList()
  if (itemCount == 12) return listOf(0, 3, 6, 9, 11)
  val last = itemCount - 1
  return listOf(0, last / 3, (last * 2) / 3, last).distinct()
}

internal fun buildXAxisTickLabels(
  items: List<EnergyPeriodEntity>,
  granularity: PeriodGranularity,
): List<String> {
  return buildXAxisTickIndices(items.size).map { idx ->
    SolarFormatters.formatShortPeriodAxisLabel(items[idx].dateIso, granularity)
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EnergyPeriodHistoryCard(
  selectedGranularity: PeriodGranularity,
  itemsGranularity: PeriodGranularity,
  periods: List<EnergyPeriodEntity>,
  selectedMonthIso: String = "",
  selectedYearIso: String = "",
  canSelectPreviousMonth: Boolean = true,
  canSelectNextMonth: Boolean = false,
  canSelectPreviousYear: Boolean = true,
  canSelectNextYear: Boolean = false,
  cloudTotalOverrideKwh: Double? = null,
  isSyncingHistory: Boolean,
  historySyncMessage: String?,
  lastSyncMillis: Long = 0L,
  hasConfiguredPlant: Boolean,
  onSelectGranularity: (PeriodGranularity) -> Unit,
  onPreviousPeriod: () -> Unit = {},
  onNextPeriod: () -> Unit = {},
  onSyncHistory: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val effectiveGranularity =
    if (selectedGranularity == PeriodGranularity.YEAR) PeriodGranularity.YEAR
    else PeriodGranularity.DAY

  val chartItems =
    remember(periods, effectiveGranularity) {
      val sorted = periods.sortedBy { it.dateIso }
      if (effectiveGranularity == PeriodGranularity.YEAR) {
        sorted.takeLast(12)
      } else {
        sorted.takeLast(31)
      }
    }

  var selectedBarDateIso by remember(effectiveGranularity, selectedMonthIso, selectedYearIso) {
    mutableStateOf<String?>(null)
  }
  val selectedBar =
    remember(chartItems, selectedBarDateIso) {
      chartItems.firstOrNull { it.dateIso == selectedBarDateIso }
    }

  val xAxisLabels =
    remember(chartItems, itemsGranularity) {
      buildXAxisTickLabels(chartItems, itemsGranularity)
    }

  val totalSumKwh = remember(periods) { periods.sumOf { it.totalKwh } }
  val totalLivoltekKwh = remember(periods) { periods.sumOf { it.livoltekKwh } }
  val hasLivoltekData = totalLivoltekKwh > 0.001
  var showTable by remember { mutableStateOf(false) }
  val displayTotalKwh =
    if (cloudTotalOverrideKwh != null && cloudTotalOverrideKwh > totalSumKwh + 0.01) {
      cloudTotalOverrideKwh
    } else {
      totalSumKwh
    }
  val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
  val primaryColor = MaterialTheme.colorScheme.primary
  val stubBarColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)

  Card(
    modifier = modifier.fillMaxWidth().testTag("period_history_card"),
    shape = MaterialTheme.shapes.large,
    colors =
      CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
      ),
  ) {
    Column(modifier = Modifier.padding(18.dp)) {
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
          Icon(
            imageVector = Icons.Outlined.BarChart,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
          )
          Column {
            Text(
              text = stringResource(R.string.period_history_title),
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
            val syncSuffix =
              if (lastSyncMillis > 0L) {
                " · API ${SolarFormatters.formatShortDateTime(lastSyncMillis)}"
              } else {
                ""
              }
            val unitLabel =
              if (effectiveGranularity == PeriodGranularity.YEAR) {
                "${chartItems.size} meses"
              } else {
                "${chartItems.size} dias"
              }
            val evSuffix =
              if (hasLivoltekData) " · EV ${SolarFormatters.formatKwh(totalLivoltekKwh)}" else ""
            Text(
              text =
                if (chartItems.isNotEmpty() || displayTotalKwh > 0.0 || hasLivoltekData) {
                  "$unitLabel · Solar ${SolarFormatters.formatKwh(displayTotalKwh)}$evSuffix$syncSuffix"
                } else {
                  "Acumulado local + nuvem"
                },
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        OutlinedButton(
          onClick = onSyncHistory,
          enabled = hasConfiguredPlant && !isSyncingHistory,
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          modifier = Modifier.minimumInteractiveComponentSize().testTag("sync_history_button"),
        ) {
          if (isSyncingHistory) {
            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
            Spacer(modifier = Modifier.width(6.dp))
            Text("Buscando…", style = MaterialTheme.typography.labelMedium)
          } else {
            Icon(
              imageVector = Icons.Rounded.CloudSync,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = stringResource(R.string.sync_history_cta),
              style = MaterialTheme.typography.labelMedium,
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(12.dp))

      SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        DISPLAY_GRANULARITIES.forEachIndexed { index, granularity ->
          val tag =
            if (granularity == PeriodGranularity.YEAR) "tab_period_year" else "tab_period_day"
          SegmentedButton(
            selected = effectiveGranularity == granularity,
            onClick = { onSelectGranularity(granularity) },
            shape =
              SegmentedButtonDefaults.itemShape(
                index = index,
                count = DISPLAY_GRANULARITIES.size,
              ),
            modifier = Modifier.testTag(tag),
          ) {
            Text(
              text = granularity.labelPt,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      val periodTitle =
        if (effectiveGranularity == PeriodGranularity.YEAR) {
          "Meses de $selectedYearIso"
        } else {
          "Dias de ${SolarFormatters.formatPeriodLabel(selectedMonthIso, PeriodGranularity.MONTH)}"
        }
      val canGoPrev =
        if (effectiveGranularity == PeriodGranularity.YEAR) canSelectPreviousYear
        else canSelectPreviousMonth
      val canGoNext =
        if (effectiveGranularity == PeriodGranularity.YEAR) canSelectNextYear
        else canSelectNextMonth

      Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          IconButton(
            onClick = onPreviousPeriod,
            enabled = canGoPrev,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("period_prev_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
              contentDescription = "Período anterior",
            )
          }
          Text(
            text = periodTitle,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag("period_navigator_title"),
          )
          IconButton(
            onClick = onNextPeriod,
            enabled = canGoNext,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("period_next_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
              contentDescription = "Próximo período",
            )
          }
        }
      }

      if (!historySyncMessage.isNullOrBlank()) {
        Spacer(modifier = Modifier.height(10.dp))
        Surface(
          color = MaterialTheme.colorScheme.surfaceContainer,
          shape = MaterialTheme.shapes.small,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = historySyncMessage,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
          )
        }
      }

      Spacer(modifier = Modifier.height(14.dp))

      if (chartItems.isEmpty()) {
        Text(
          text = stringResource(R.string.period_history_empty),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(vertical = 8.dp),
        )
      } else {
        // Legend + peak KPI
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            LegendDot(color = SolarAmber, label = "Hoymiles")
            LegendDot(color = HyxiCyan, label = "HYXI")
            LegendDot(color = LivoltekViolet, label = "Livoltek (EV)")
          }
          FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            val peakSolarKwh = chartItems.maxOf { it.totalKwh }
            Text(
              text = "Pico solar ${SolarFormatters.formatKwh(peakSolarKwh)}",
              style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
              color = MaterialTheme.colorScheme.primary,
            )
            if (hasLivoltekData) {
              val peakEvKwh = chartItems.maxOf { it.livoltekKwh }
              Text(
                text = "Pico EV ${SolarFormatters.formatKwh(peakEvKwh)}",
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                color = LivoltekViolet,
              )
            }
          }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Interactive stacked Canvas bar chart (tap or horizontal scrub selects a bar)
        Canvas(
          modifier =
            Modifier.fillMaxWidth()
              .height(156.dp)
              .testTag("energy_history_bar_chart")
              .pointerInput(chartItems) {
                detectTapGestures { offset ->
                  if (chartItems.isNotEmpty() && size.width > 0) {
                    val idx =
                      ((offset.x / size.width.toFloat()) * chartItems.size)
                        .toInt()
                        .coerceIn(0, chartItems.lastIndex)
                    val tappedKey = chartItems[idx].dateIso
                    selectedBarDateIso = if (selectedBarDateIso == tappedKey) null else tappedKey
                  }
                }
              }
              .pointerInput(chartItems) {
                detectHorizontalDragGestures { change, _ ->
                  change.consume()
                  if (chartItems.isNotEmpty() && size.width > 0) {
                    val idx =
                      ((change.position.x / size.width.toFloat()) * chartItems.size)
                        .toInt()
                        .coerceIn(0, chartItems.lastIndex)
                    selectedBarDateIso = chartItems[idx].dateIso
                  }
                }
              },
        ) {
          val w = size.width
          val h = size.height
          val topPad = 12.dp.toPx()
          val bottomPad = 4.dp.toPx()
          val usableHeight = (h - topPad - bottomPad).coerceAtLeast(1f)

          for (step in 0..2) {
            val y = topPad + (usableHeight * step / 2f)
            drawLine(
              color = gridColor,
              start = Offset(0f, y),
              end = Offset(w, y),
              strokeWidth = 1.dp.toPx(),
            )
          }

          val maxTotal =
            chartItems
              .maxOf { maxOf(it.totalKwh, it.livoltekKwh) }
              .coerceAtLeast(0.1)
          val count = chartItems.size.coerceAtLeast(1)
          val slotWidth = w / count.toFloat()
          val corner = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
          val hasSelection = selectedBar != null
          val baseBottom = topPad + usableHeight
          val barSeriesCount = 1 + (if (hasLivoltekData) 1 else 0)

          chartItems.forEachIndexed { idx, period ->
            val slotLeft = idx * slotWidth
            val isSelected = selectedBar?.dateIso == period.dateIso
            val alpha = if (!hasSelection || isSelected) 1f else 0.45f

            if (isSelected) {
              drawRoundRect(
                color = primaryColor.copy(alpha = 0.14f),
                topLeft = Offset(slotLeft + slotWidth * 0.04f, topPad - 4.dp.toPx()),
                size = Size(slotWidth * 0.92f, usableHeight + 6.dp.toPx()),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
              )
            }

            val totalRatio = (period.totalKwh / maxTotal).toFloat().coerceIn(0f, 1f)
            val totalHeight =
              (usableHeight * totalRatio).coerceAtLeast(
                if (period.totalKwh > 0.0) 3.dp.toPx() else 0f
              )
            val evRatio = (period.livoltekKwh / maxTotal).toFloat().coerceIn(0f, 1f)
            val evHeight =
              (usableHeight * evRatio).coerceAtLeast(
                if (period.livoltekKwh > 0.001) 3.dp.toPx() else 0f
              )

            val groupWidth =
              if (barSeriesCount == 1) (slotWidth * 0.60f).coerceIn(5.dp.toPx(), 32.dp.toPx())
              else (slotWidth * 0.78f).coerceIn(7.dp.toPx(), 40.dp.toPx())
            val gap =
              if (barSeriesCount == 1) 0f
              else (slotWidth * 0.06f).coerceIn(1.dp.toPx(), 3.dp.toPx())
            val singleBarWidth =
              ((groupWidth - gap * (barSeriesCount - 1)) / barSeriesCount.toFloat())
                .coerceAtLeast(2.dp.toPx())
            var cursorX = slotLeft + (slotWidth - groupWidth) / 2f

            val hasAnyBar = totalHeight > 0.1f || evHeight > 0.1f
            if (!hasAnyBar) {
              drawRoundRect(
                color = stubBarColor.copy(alpha = if (isSelected) 0.8f else 0.35f),
                topLeft = Offset(cursorX, baseBottom - 2.dp.toPx()),
                size = Size(groupWidth, 2.dp.toPx()),
                cornerRadius = corner,
              )
            } else {
              // 1. Solar stacked (Hoymiles + HYXI)
              if (totalHeight > 0.1f) {
                val hHeight =
                  if (period.totalKwh > 0.0001) {
                    (totalHeight * (period.hoymilesKwh / period.totalKwh).toFloat())
                      .coerceAtLeast(0f)
                  } else {
                    0f
                  }
                val xHeight = (totalHeight - hHeight).coerceAtLeast(0f)
                if (hHeight > 0.5f) {
                  drawRoundRect(
                    color = SolarAmber.copy(alpha = alpha),
                    topLeft = Offset(cursorX, baseBottom - hHeight),
                    size = Size(singleBarWidth, hHeight),
                    cornerRadius = corner,
                  )
                }
                if (xHeight > 0.5f) {
                  drawRoundRect(
                    color = HyxiCyan.copy(alpha = alpha),
                    topLeft = Offset(cursorX, baseBottom - hHeight - xHeight),
                    size = Size(singleBarWidth, xHeight),
                    cornerRadius = corner,
                  )
                }
              }
              cursorX += singleBarWidth + gap

              // 2. Livoltek EV
              if (hasLivoltekData && evHeight > 0.1f) {
                drawRoundRect(
                  color = LivoltekViolet.copy(alpha = alpha),
                  topLeft = Offset(cursorX, baseBottom - evHeight),
                  size = Size(singleBarWidth, evHeight),
                  cornerRadius = corner,
                )
              }
            }

            if (isSelected) {
              val tallest = maxOf(totalHeight, evHeight)
              val markerY = (baseBottom - tallest - 6.dp.toPx()).coerceAtLeast(5.dp.toPx())
              drawCircle(
                color = primaryColor,
                radius = 3.dp.toPx(),
                center = Offset(slotLeft + slotWidth / 2f, markerY),
              )
            }
          }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
          modifier = Modifier.fillMaxWidth().testTag("chart_x_axis_labels"),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          xAxisLabels.forEach { label ->
            Text(
              text = label,
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
            )
          }
        }

        Spacer(modifier = Modifier.height(12.dp))

        AnimatedContent(
          targetState = selectedBar,
          label = "selected_bar_detail",
        ) { period ->
          if (period != null) {
            SelectedBarDetailCard(
              period = period,
              granularity = itemsGranularity,
              showLivoltekAlways = hasLivoltekData,
              onClearSelection = { selectedBarDateIso = null },
            )
          } else {
            Surface(
              color = MaterialTheme.colorScheme.surfaceContainer,
              shape = MaterialTheme.shapes.small,
              modifier = Modifier.fillMaxWidth().testTag("chart_tap_hint"),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.TouchApp,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(18.dp),
                )
                Text(
                  text = "Toque em uma barra do gráfico para ver os detalhes.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(6.dp))

        TextButton(
          onClick = { showTable = !showTable },
          modifier = Modifier.minimumInteractiveComponentSize().testTag("toggle_history_table_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.TableChart,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(text = if (showTable) "Ocultar tabela" else "Ver tabela")
        }

        if (showTable) {
          HistoricalComparisonTable(
            items = chartItems.sortedByDescending { it.dateIso },
            granularity = itemsGranularity,
          )
        }
      }
    }
  }
}

@Composable
private fun LegendDot(color: Color, label: String) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun SelectedBarDetailCard(
  period: EnergyPeriodEntity,
  granularity: PeriodGranularity,
  showLivoltekAlways: Boolean = false,
  onClearSelection: () -> Unit,
) {
  val total = period.totalKwh.coerceAtLeast(0.0)
  val hPct = if (total > 0.0001) ((period.hoymilesKwh / total) * 100.0).toInt().coerceIn(0, 100) else 0
  val xPct = if (total > 0.0001) (100 - hPct).coerceIn(0, 100) else 0

  Surface(
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    shape = MaterialTheme.shapes.medium,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    modifier = Modifier.fillMaxWidth().testTag("selected_bar_detail_card"),
  ) {
    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = SolarFormatters.formatPeriodLabel(period.dateIso, granularity),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text =
              if (total > 0.0001) "Total: ${SolarFormatters.formatKwh(total)}"
              else "Sem geração registrada",
            style =
              MaterialTheme.typography.titleMedium.copy(
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
              ),
            color = MaterialTheme.colorScheme.primary,
          )
        }
        IconButton(
          onClick = onClearSelection,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("clear_selected_bar_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = "Fechar detalhes",
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        SourceBreakdownPill(
          label = "Hoymiles ($hPct%)",
          valueText = SolarFormatters.formatKwh(period.hoymilesKwh),
          accentColor = SolarAmber,
          modifier = Modifier.weight(1f),
        )
        SourceBreakdownPill(
          label = "HYXI ($xPct%)",
          valueText = SolarFormatters.formatKwh(period.hyxiKwh),
          accentColor = HyxiCyan,
          modifier = Modifier.weight(1f),
        )
      }

      if (showLivoltekAlways || period.livoltekKwh > 0.0001 || period.livoltekCharges > 0 || period.livoltekAvailable) {
        Spacer(modifier = Modifier.height(8.dp))
        val netBalance = period.netBalanceKwh
        val netColor = if (netBalance >= -0.004) SolarEmerald else MaterialTheme.colorScheme.error
        val evLabel =
          if (period.livoltekCharges > 0) "Livoltek EV (${period.livoltekCharges} rec.)"
          else "Livoltek EV"
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          SourceBreakdownPill(
            label = evLabel,
            valueText = SolarFormatters.formatKwh(period.livoltekKwh),
            accentColor = LivoltekViolet,
            modifier = Modifier.weight(1f),
          )
          SourceBreakdownPill(
            label = "Balanço líquido",
            valueText = SolarFormatters.formatSignedKwh(netBalance),
            accentColor = netColor,
            valueColor = netColor,
            modifier = Modifier.weight(1f),
          )
        }
      }
    }
  }
}

@Composable
private fun HistoricalComparisonTable(
  items: List<EnergyPeriodEntity>,
  granularity: PeriodGranularity,
) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceContainer,
    shape = MaterialTheme.shapes.small,
    modifier = Modifier.fillMaxWidth().testTag("history_comparison_table"),
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .horizontalScroll(rememberScrollState())
          .padding(10.dp),
    ) {
      Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(bottom = 6.dp),
      ) {
        TableHeaderCell("Período", widthDp = 76)
        TableHeaderCell("Hoym.", widthDp = 72, color = SolarAmber)
        TableHeaderCell("HYXI", widthDp = 72, color = HyxiCyan)
        TableHeaderCell("EV", widthDp = 72, color = LivoltekViolet)
      }
      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
      items.forEachIndexed { idx, row ->
        Row(
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          modifier = Modifier.padding(vertical = 6.dp),
        ) {
          TableBodyCell(
            SolarFormatters.formatShortPeriodAxisLabel(row.dateIso, granularity),
            widthDp = 76,
          )
          TableBodyCell(formatCompactNum(row.hoymilesKwh), widthDp = 72)
          TableBodyCell(formatCompactNum(row.hyxiKwh), widthDp = 72)
          TableBodyCell(formatCompactNum(row.livoltekKwh), widthDp = 72)
        }
        if (idx < items.lastIndex) {
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
        }
      }
    }
  }
}

@Composable
private fun TableHeaderCell(
  text: String,
  widthDp: Int,
  color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
  Text(
    text = text,
    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
    color = color,
    modifier = Modifier.width(widthDp.dp),
    maxLines = 1,
  )
}

@Composable
private fun TableBodyCell(
  text: String,
  widthDp: Int,
) {
  Text(
    text = text,
    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
    color = MaterialTheme.colorScheme.onSurface,
    modifier = Modifier.width(widthDp.dp),
    maxLines = 1,
  )
}

private fun formatCompactNum(value: Double): String =
  String.format(java.util.Locale.forLanguageTag("pt-BR"), "%.2f", value)

@Composable
private fun SourceBreakdownPill(
  label: String,
  valueText: String,
  accentColor: Color,
  valueColor: Color = MaterialTheme.colorScheme.onSurface,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceContainer,
    shape = MaterialTheme.shapes.small,
    modifier = modifier,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(accentColor))
      Column {
        Text(
          text = label,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = valueText,
          style =
            MaterialTheme.typography.labelLarge.copy(
              fontFamily = MonoFontFamily,
              fontWeight = FontWeight.SemiBold,
            ),
          color = valueColor,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}
