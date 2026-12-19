package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.TuyaExportTeal
import com.example.ui.theme.TuyaImportOrange
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
fun TuyaDailyBalanceCard(
  dailyPeriods: List<EnergyPeriodEntity>,
  modifier: Modifier = Modifier,
) {
  val nowDayIso = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
  val nowMonthIso = remember(nowDayIso) { nowDayIso.take(7) }
  var selectedMonthIso by remember { mutableStateOf(nowMonthIso) }

  val earliestMonthIso =
    remember(dailyPeriods, nowMonthIso) {
      dailyPeriods
        .filter { it.tuyaAvailable || it.tuyaImportKwh > 0.0001 || it.tuyaExportKwh > 0.0001 }
        .minOfOrNull { it.dateIso.take(7) }
        ?: nowMonthIso
    }

  val canGoPrev = selectedMonthIso > earliestMonthIso && selectedMonthIso > "2022-01"
  val canGoNext = selectedMonthIso < nowMonthIso

  val monthItems =
    remember(dailyPeriods, selectedMonthIso, nowDayIso) {
      dailyPeriods
        .filter { it.dateIso.startsWith("$selectedMonthIso-") && it.dateIso <= nowDayIso }
        .sortedBy { it.dateIso }
        .takeLast(31)
    }

  val hasTuyaDataInMonth =
    remember(monthItems) {
      monthItems.any { it.tuyaAvailable || it.tuyaImportKwh > 0.0001 || it.tuyaExportKwh > 0.0001 }
    }

  val totalExportKwh = remember(monthItems) { monthItems.sumOf { it.tuyaExportKwh } }
  val totalImportKwh = remember(monthItems) { monthItems.sumOf { it.tuyaImportKwh } }
  val totalBalanceKwh = totalExportKwh - totalImportKwh

  var selectedDateIso by remember(selectedMonthIso) { mutableStateOf<String?>(null) }
  val selectedItem =
    remember(monthItems, selectedDateIso) { monthItems.firstOrNull { it.dateIso == selectedDateIso } }

  val xAxisLabels =
    remember(monthItems) { buildXAxisTickLabels(monthItems, PeriodGranularity.DAY) }

  val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
  val zeroLineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
  val primaryColor = MaterialTheme.colorScheme.primary
  val stubBarColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
  val balanceColor = if (totalBalanceKwh >= -0.004) TuyaExportTeal else TuyaImportOrange

  Card(
    modifier = modifier.fillMaxWidth().testTag("tuya_balance_chart_card"),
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
            imageVector = Icons.Rounded.Balance,
            contentDescription = null,
            tint = balanceColor,
          )
          Column {
            Text(
              text = stringResource(R.string.tuya_balance_chart_title),
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = stringResource(R.string.tuya_balance_chart_subtitle),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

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
            onClick = { selectedMonthIso = shiftYearMonth(selectedMonthIso, -1) },
            enabled = canGoPrev,
            modifier =
              Modifier.minimumInteractiveComponentSize().testTag("tuya_balance_prev_month"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
              contentDescription = "Mês anterior",
            )
          }
          Text(
            text = "Dias de ${SolarFormatters.formatPeriodLabel(selectedMonthIso, PeriodGranularity.MONTH)}",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
          IconButton(
            onClick = { selectedMonthIso = shiftYearMonth(selectedMonthIso, 1) },
            enabled = canGoNext,
            modifier =
              Modifier.minimumInteractiveComponentSize().testTag("tuya_balance_next_month"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
              contentDescription = "Próximo mês",
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(12.dp))

      if (!hasTuyaDataInMonth) {
        Text(
          text = stringResource(R.string.tuya_balance_chart_empty),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(vertical = 8.dp),
        )
      } else {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          TuyaSummaryStatPill(
            label = "Injetado",
            value = SolarFormatters.formatKwh(totalExportKwh),
            color = TuyaExportTeal,
            modifier = Modifier.weight(1f),
          )
          TuyaSummaryStatPill(
            label = "Consumido",
            value = SolarFormatters.formatKwh(totalImportKwh),
            color = TuyaImportOrange,
            modifier = Modifier.weight(1f),
          )
          TuyaSummaryStatPill(
            label = "Saldo",
            value = SolarFormatters.formatSignedKwh(totalBalanceKwh),
            color = balanceColor,
            modifier = Modifier.weight(1f),
          )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BalanceLegendDot(color = TuyaExportTeal, label = "Saldo positivo (+)")
            BalanceLegendDot(color = TuyaImportOrange, label = "Saldo negativo (−)")
          }
        }

        Spacer(modifier = Modifier.height(8.dp))

        val maxAbsBalance =
          remember(monthItems) {
            monthItems
              .maxOfOrNull { abs(it.tuyaExportKwh - it.tuyaImportKwh) }
              ?.coerceAtLeast(0.5)
              ?: 0.5
          }

        Canvas(
          modifier =
            Modifier.fillMaxWidth()
              .height(172.dp)
              .testTag("tuya_balance_bar_chart")
              .pointerInput(monthItems) {
                detectTapGestures { offset ->
                  if (monthItems.isNotEmpty() && size.width > 0) {
                    val idx =
                      ((offset.x / size.width.toFloat()) * monthItems.size)
                        .toInt()
                        .coerceIn(0, monthItems.lastIndex)
                    val tappedKey = monthItems[idx].dateIso
                    selectedDateIso = if (selectedDateIso == tappedKey) null else tappedKey
                  }
                }
              }
              .pointerInput(monthItems) {
                detectHorizontalDragGestures { change, _ ->
                  change.consume()
                  if (monthItems.isNotEmpty() && size.width > 0) {
                    val idx =
                      ((change.position.x / size.width.toFloat()) * monthItems.size)
                        .toInt()
                        .coerceIn(0, monthItems.lastIndex)
                    selectedDateIso = monthItems[idx].dateIso
                  }
                }
              },
        ) {
          val w = size.width
          val h = size.height
          val topPad = 12.dp.toPx()
          val bottomPad = 12.dp.toPx()
          val halfHeight = ((h - topPad - bottomPad) / 2f).coerceAtLeast(1f)
          val zeroY = topPad + halfHeight

          // Reference lines: +max, 0, -max
          drawLine(
            color = gridColor,
            start = Offset(0f, topPad),
            end = Offset(w, topPad),
            strokeWidth = 1.dp.toPx(),
          )
          drawLine(
            color = gridColor,
            start = Offset(0f, h - bottomPad),
            end = Offset(w, h - bottomPad),
            strokeWidth = 1.dp.toPx(),
          )
          drawLine(
            color = zeroLineColor,
            start = Offset(0f, zeroY),
            end = Offset(w, zeroY),
            strokeWidth = 1.25.dp.toPx(),
          )

          val count = monthItems.size.coerceAtLeast(1)
          val slotWidth = w / count.toFloat()
          val barWidth = (slotWidth * 0.62f).coerceIn(4.dp.toPx(), 24.dp.toPx())
          val corner = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
          val hasSelection = selectedItem != null

          monthItems.forEachIndexed { idx, period ->
            val slotLeft = idx * slotWidth
            val barLeft = slotLeft + (slotWidth - barWidth) / 2f
            val isSelected = selectedItem?.dateIso == period.dateIso
            val alpha = if (!hasSelection || isSelected) 1f else 0.42f
            val hasReading =
              period.tuyaAvailable || period.tuyaImportKwh > 0.0001 || period.tuyaExportKwh > 0.0001
            val net = period.tuyaExportKwh - period.tuyaImportKwh

            if (isSelected) {
              drawRoundRect(
                color = primaryColor.copy(alpha = 0.14f),
                topLeft = Offset(slotLeft + slotWidth * 0.05f, 4.dp.toPx()),
                size = Size(slotWidth * 0.90f, h - 8.dp.toPx()),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
              )
            }

            if (!hasReading || abs(net) <= 0.004) {
              drawRoundRect(
                color = stubBarColor.copy(alpha = if (isSelected) 0.9f else 0.45f),
                topLeft = Offset(barLeft, zeroY - 1.5.dp.toPx()),
                size = Size(barWidth, 3.dp.toPx()),
                cornerRadius = corner,
              )
            } else {
              val ratio = (abs(net) / maxAbsBalance).toFloat().coerceIn(0f, 1f)
              val barHeight = (halfHeight * ratio).coerceAtLeast(4.dp.toPx())
              val isPositive = net > 0.0
              val color = if (isPositive) TuyaExportTeal else TuyaImportOrange
              val topY = if (isPositive) zeroY - barHeight else zeroY
              drawRoundRect(
                color = color.copy(alpha = alpha),
                topLeft = Offset(barLeft, topY),
                size = Size(barWidth, barHeight),
                cornerRadius = corner,
              )
            }
          }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Row(
          modifier = Modifier.fillMaxWidth(),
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

        Spacer(modifier = Modifier.height(10.dp))

        AnimatedContent(
          targetState = selectedItem,
          label = "selected_tuya_day_detail",
        ) { period ->
          if (period != null) {
            SelectedTuyaDayDetailCard(
              period = period,
              onClearSelection = { selectedDateIso = null },
            )
          } else {
            Surface(
              color = MaterialTheme.colorScheme.surfaceContainer,
              shape = MaterialTheme.shapes.small,
              modifier = Modifier.fillMaxWidth(),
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
                  text = "Toque em uma barra para ver o saldo, injetado e consumido do dia.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun TuyaSummaryStatPill(
  label: String,
  value: String,
  color: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceContainer,
    shape = MaterialTheme.shapes.small,
    modifier = modifier,
  ) {
    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
      )
      Text(
        text = value,
        style =
          MaterialTheme.typography.labelLarge.copy(
            fontFamily = MonoFontFamily,
            fontWeight = FontWeight.Bold,
          ),
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun BalanceLegendDot(color: Color, label: String) {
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
private fun SelectedTuyaDayDetailCard(
  period: EnergyPeriodEntity,
  onClearSelection: () -> Unit,
) {
  val balance = period.tuyaExportKwh - period.tuyaImportKwh
  val balanceColor = if (balance >= -0.004) TuyaExportTeal else TuyaImportOrange

  Surface(
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    shape = MaterialTheme.shapes.medium,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    modifier = Modifier.fillMaxWidth().testTag("selected_tuya_day_detail_card"),
  ) {
    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = SolarFormatters.formatPeriodLabel(period.dateIso, PeriodGranularity.DAY),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "Saldo: ${SolarFormatters.formatSignedKwh(balance)}",
            style =
              MaterialTheme.typography.titleMedium.copy(
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
              ),
            color = balanceColor,
          )
        }
        IconButton(
          onClick = onClearSelection,
          modifier = Modifier.minimumInteractiveComponentSize(),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = "Fechar detalhes",
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Spacer(modifier = Modifier.height(8.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        TuyaSummaryStatPill(
          label = "Injetado",
          value = SolarFormatters.formatKwh(period.tuyaExportKwh),
          color = TuyaExportTeal,
          modifier = Modifier.weight(1f),
        )
        TuyaSummaryStatPill(
          label = "Consumido",
          value = SolarFormatters.formatKwh(period.tuyaImportKwh),
          color = TuyaImportOrange,
          modifier = Modifier.weight(1f),
        )
      }
    }
  }
}

private fun shiftYearMonth(yearMonthIso: String, deltaMonths: Int): String {
  val parts = yearMonthIso.split("-")
  val y = parts.getOrNull(0)?.toIntOrNull() ?: return yearMonthIso
  val m = parts.getOrNull(1)?.toIntOrNull() ?: return yearMonthIso
  val cal =
    Calendar.getInstance().apply {
      set(Calendar.YEAR, y)
      set(Calendar.MONTH, m - 1)
      set(Calendar.DAY_OF_MONTH, 1)
      add(Calendar.MONTH, deltaMonths)
    }
  return SimpleDateFormat("yyyy-MM", Locale.US).format(cal.time)
}
