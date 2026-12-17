package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.preferences.InsightsDateRange
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private enum class ActiveDatePickerTarget {
  START,
  END,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsDateRangeDialog(
  initialRange: InsightsDateRange,
  todayIso: String,
  onDismiss: () -> Unit,
  onConfirm: (InsightsDateRange) -> Unit,
) {
  var draftStartIso by remember(initialRange) { mutableStateOf(initialRange.startDateIso) }
  var draftUseTodayAsEnd by remember(initialRange) { mutableStateOf(initialRange.useTodayAsEnd) }
  var draftEndIso by remember(initialRange) {
    mutableStateOf(initialRange.endDateIso ?: todayIso)
  }
  var activePicker by remember { mutableStateOf<ActiveDatePickerTarget?>(null) }

  val effectiveEndIso = if (draftUseTodayAsEnd) todayIso else (draftEndIso.ifBlank { todayIso })
  val isInvalidOrder = draftStartIso != null && draftStartIso!! > effectiveEndIso

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = "Período dos Insights",
        style = MaterialTheme.typography.titleLarge,
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
          text = "Escolha o intervalo considerado para os recordes e médias (útil após expandir sua usina).",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // Start date row
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
          modifier =
            Modifier.fillMaxWidth()
              .minimumInteractiveComponentSize()
              .clickable { activePicker = ActiveDatePickerTarget.START }
              .testTag("insights_start_date_row"),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              modifier = Modifier.weight(1f),
            ) {
              Icon(
                imageVector = Icons.Rounded.DateRange,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
              )
              Column {
                Text(
                  text = "Data inicial",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = draftStartIso?.let { formatIsoToBr(it) } ?: "Desde o início",
                  style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
            }
            if (draftStartIso != null) {
              IconButton(
                onClick = { draftStartIso = null },
                modifier = Modifier.minimumInteractiveComponentSize().testTag("clear_insights_start_date"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Close,
                  contentDescription = "Limpar data inicial",
                  modifier = Modifier.size(18.dp),
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }

        // Toggle: always use today() as end date
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.surfaceContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable {
                  draftUseTodayAsEnd = !draftUseTodayAsEnd
                  if (!draftUseTodayAsEnd && draftEndIso.isBlank()) {
                    draftEndIso = todayIso
                  }
                }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
              Text(
                text = "Data final sempre hoje",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text =
                  if (draftUseTodayAsEnd) "Usa automaticamente a data atual (${formatIsoToBr(todayIso)})"
                  else "Definir uma data final fixa",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = draftUseTodayAsEnd,
              onCheckedChange = { checked ->
                draftUseTodayAsEnd = checked
                if (!checked && draftEndIso.isBlank()) {
                  draftEndIso = todayIso
                }
              },
              modifier = Modifier.testTag("insights_use_today_switch"),
            )
          }
        }

        AnimatedVisibility(visible = !draftUseTodayAsEnd) {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            modifier =
              Modifier.fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable { activePicker = ActiveDatePickerTarget.END }
                .testTag("insights_end_date_row"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.CalendarToday,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
              )
              Column {
                Text(
                  text = "Data final fixa",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = formatIsoToBr(draftEndIso.ifBlank { todayIso }),
                  style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
            }
          }
        }

        if (isInvalidOrder) {
          Text(
            text = "A data inicial não pode ser posterior à data final.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
          )
        }

        Spacer(modifier = Modifier.height(2.dp))

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.End,
        ) {
          TextButton(
            onClick = {
              draftStartIso = null
              draftUseTodayAsEnd = true
              draftEndIso = todayIso
            },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("reset_insights_range_button"),
          ) {
            Text("Todo o histórico")
          }
        }
      }
    },
    confirmButton = {
      Button(
        enabled = !isInvalidOrder,
        onClick = {
          onConfirm(
            InsightsDateRange(
              startDateIso = draftStartIso,
              endDateIso = if (draftUseTodayAsEnd) null else draftEndIso.ifBlank { todayIso },
              useTodayAsEnd = draftUseTodayAsEnd,
            ),
          )
        },
        modifier = Modifier.minimumInteractiveComponentSize().testTag("apply_insights_range_button"),
      ) {
        Text("Aplicar")
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.minimumInteractiveComponentSize(),
      ) {
        Text("Cancelar")
      }
    },
  )

  val pickerTarget = activePicker
  if (pickerTarget != null) {
    val initialIso =
      when (pickerTarget) {
        ActiveDatePickerTarget.START -> draftStartIso ?: todayIso
        ActiveDatePickerTarget.END -> draftEndIso.ifBlank { todayIso }
      }
    val initialMillis = isoDateToUtcMillis(initialIso)
    val minMillis = isoDateToUtcMillis(MIN_SELECTABLE_ISO) ?: 0L
    val maxMillis = isoDateToUtcMillis(todayIso) ?: Long.MAX_VALUE

    val datePickerState =
      rememberDatePickerState(
        initialSelectedDateMillis = initialMillis,
        selectableDates =
          object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean {
              return utcTimeMillis in minMillis..maxMillis
            }

            override fun isSelectableYear(year: Int): Boolean {
              val todayYear = todayIso.take(4).toIntOrNull() ?: 2030
              return year in 2022..todayYear
            }
          },
      )

    DatePickerDialog(
      onDismissRequest = { activePicker = null },
      confirmButton = {
        TextButton(
          onClick = {
            val selectedIso = datePickerState.selectedDateMillis?.let { utcMillisToIsoDate(it) }
            if (selectedIso != null) {
              when (pickerTarget) {
                ActiveDatePickerTarget.START -> {
                  draftStartIso = selectedIso
                  if (!draftUseTodayAsEnd && draftEndIso < selectedIso) {
                    draftEndIso = selectedIso
                  }
                }
                ActiveDatePickerTarget.END -> {
                  draftEndIso = selectedIso
                }
              }
            }
            activePicker = null
          },
        ) {
          Text("OK")
        }
      },
      dismissButton = {
        TextButton(onClick = { activePicker = null }) {
          Text("Cancelar")
        }
      },
    ) {
      DatePicker(state = datePickerState)
    }
  }
}

internal fun formatInsightsRangeSummary(
  range: InsightsDateRange,
  todayIso: String,
): String {
  val startLabel = range.startDateIso?.let { formatIsoToBr(it) } ?: "Início"
  val endLabel =
    if (range.useTodayAsEnd) "Hoje"
    else range.endDateIso?.let { formatIsoToBr(it) } ?: formatIsoToBr(todayIso)
  return if (!range.isCustom) {
    "Todo período → Hoje"
  } else {
    "$startLabel → $endLabel"
  }
}

private fun formatIsoToBr(dateIso: String): String {
  val parts = dateIso.split("-")
  if (parts.size != 3) return dateIso
  return "${parts[2]}/${parts[1]}/${parts[0]}"
}

private fun isoDateToUtcMillis(dateIso: String): Long? {
  return runCatching {
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
      timeZone = TimeZone.getTimeZone("UTC")
    }
    sdf.parse(dateIso)?.time
  }.getOrNull()
}

private fun utcMillisToIsoDate(millis: Long): String {
  val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
    timeZone = TimeZone.getTimeZone("UTC")
  }
  return sdf.format(Date(millis))
}

private const val MIN_SELECTABLE_ISO = "2022-01-01"
