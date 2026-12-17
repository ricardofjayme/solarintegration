package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.EnergyPeriodEntity
import com.example.data.local.PeriodGranularity
import com.example.data.preferences.InsightsDateRange
import com.example.ui.theme.MonoFontFamily
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class SolarGenerationInsights(
  val bestDay: EnergyPeriodEntity?,
  val worstDay: EnergyPeriodEntity?,
  val bestMonth: EnergyPeriodEntity?,
  val worstMonth: EnergyPeriodEntity?,
  val bestYear: EnergyPeriodEntity?,
  val recent30DaysAvgKwh: Double?,
  val lifetimeTotalKwh: Double,
  val activeDaysCount: Int,
  val activeMonthsCount: Int,
)

private val ISO_DATE_REGEX = Regex("""^\d{4}-\d{2}-\d{2}$""")

internal fun computeSolarInsights(
  dailyPeriods: List<EnergyPeriodEntity>,
  monthlyPeriods: List<EnergyPeriodEntity>,
  yearlyPeriods: List<EnergyPeriodEntity>,
  dateRange: InsightsDateRange = InsightsDateRange(),
  todayIso: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
  currentMonthIso: String = SimpleDateFormat("yyyy-MM", Locale.US).format(Date()),
): SolarGenerationInsights? {
  val sanitizedStart = dateRange.startDateIso?.takeIf { ISO_DATE_REGEX.matches(it) }
  val rawEnd =
    if (dateRange.useTodayAsEnd) todayIso
    else (dateRange.endDateIso?.takeIf { ISO_DATE_REGEX.matches(it) } ?: todayIso)
  val clampedEndIso = minOf(rawEnd, todayIso)
  val isCustomRange = sanitizedStart != null || !dateRange.useTodayAsEnd

  if (sanitizedStart != null && sanitizedStart > clampedEndIso) {
    return null
  }

  val startBound = sanitizedStart ?: "0000-01-01"
  val activeDays =
    dailyPeriods
      .filter {
        it.totalKwh > 0.05 &&
          it.dateIso.length == 10 &&
          it.dateIso in startBound..clampedEndIso
      }
      .sortedBy { it.dateIso }

  val activeMonths =
    if (!isCustomRange) {
      monthlyPeriods
        .filter { it.totalKwh > 0.1 && it.dateIso.length == 7 && it.dateIso <= currentMonthIso }
        .sortedBy { it.dateIso }
    } else {
      val startMonthIso = sanitizedStart?.take(7) ?: "0000-01"
      val endMonthIso = clampedEndIso.take(7)
      val daysByMonth = activeDays.groupBy { it.dateIso.take(7) }
      val cloudByMonth =
        monthlyPeriods
          .filter { it.totalKwh > 0.1 && it.dateIso.length == 7 && it.dateIso in startMonthIso..endMonthIso }
          .associateBy { it.dateIso }

      val candidateMonthKeys = (daysByMonth.keys + cloudByMonth.keys).toSortedSet()
      candidateMonthKeys.mapNotNull { ym ->
        val daysInMonth = daysByMonth[ym]
        if (!daysInMonth.isNullOrEmpty()) {
          val hKwh = daysInMonth.sumOf { it.hoymilesKwh }
          val xKwh = daysInMonth.sumOf { it.hyxiKwh }
          val totKwh = daysInMonth.sumOf { it.totalKwh }
          if (totKwh > 0.1) {
            EnergyPeriodEntity(
              periodKey = EnergyPeriodEntity.buildKey(PeriodGranularity.MONTH, ym),
              granularity = PeriodGranularity.MONTH.storageKey,
              dateIso = ym,
              hoymilesKwh = hKwh,
              hyxiKwh = xKwh,
              totalKwh = totKwh,
              hoymilesAvailable = daysInMonth.any { it.hoymilesAvailable },
              hyxiAvailable = daysInMonth.any { it.hyxiAvailable },
              updatedAtMillis = daysInMonth.maxOf { it.updatedAtMillis },
            )
          } else {
            null
          }
        } else {
          // Only reuse monthly cloud totals when the month is not clipped by start/end day bounds
          val startUnclipped = sanitizedStart == null || ym > startMonthIso || sanitizedStart.endsWith("-01")
          val endUnclipped =
            dateRange.useTodayAsEnd || ym < endMonthIso || isLastDayOfMonth(clampedEndIso)
          if (startUnclipped && endUnclipped) cloudByMonth[ym] else null
        }
      }
    }

  val activeYears =
    if (!isCustomRange) {
      yearlyPeriods
        .filter { it.totalKwh > 0.1 && it.dateIso.length == 4 }
        .sortedBy { it.dateIso }
    } else {
      activeMonths
        .groupBy { it.dateIso.take(4) }
        .toSortedMap()
        .mapNotNull { (year, monthsInYear) ->
          val totKwh = monthsInYear.sumOf { it.totalKwh }
          if (totKwh > 0.1) {
            EnergyPeriodEntity(
              periodKey = EnergyPeriodEntity.buildKey(PeriodGranularity.YEAR, year),
              granularity = PeriodGranularity.YEAR.storageKey,
              dateIso = year,
              hoymilesKwh = monthsInYear.sumOf { it.hoymilesKwh },
              hyxiKwh = monthsInYear.sumOf { it.hyxiKwh },
              totalKwh = totKwh,
              hoymilesAvailable = monthsInYear.any { it.hoymilesAvailable },
              hyxiAvailable = monthsInYear.any { it.hyxiAvailable },
              updatedAtMillis = monthsInYear.maxOf { it.updatedAtMillis },
            )
          } else {
            null
          }
        }
    }

  if (activeDays.isEmpty() && activeMonths.isEmpty() && activeYears.isEmpty()) {
    return null
  }

  val bestDay = activeDays.maxByOrNull { it.totalKwh }
  val includesToday = clampedEndIso >= todayIso
  val closedDays = if (includesToday) activeDays.filter { it.dateIso < todayIso } else activeDays
  val operationalDays =
    if (sanitizedStart == null) {
      filterOperationalDays(closedDays)
    } else if (closedDays.size >= 10) {
      val medianKwh = medianOf(closedDays.map { it.totalKwh })
      val withoutBlips =
        if (medianKwh > 0.1) closedDays.filter { it.totalKwh >= medianKwh * 0.05 } else closedDays
      if (withoutBlips.size >= 5) withoutBlips else closedDays
    } else {
      closedDays
    }
  val worstDay =
    (operationalDays.ifEmpty { closedDays.ifEmpty { activeDays } }).minByOrNull { it.totalKwh }

  val bestMonth = activeMonths.maxByOrNull { it.totalKwh }
  val endMonthIso = clampedEndIso.take(7)
  val startMonthIso = sanitizedStart?.take(7)
  val closedMonths =
    activeMonths.filter { month ->
      val isIncompleteCurrentMonth = includesToday && month.dateIso >= currentMonthIso
      val isClippedEndMonth =
        !dateRange.useTodayAsEnd && month.dateIso == endMonthIso && !isLastDayOfMonth(clampedEndIso)
      val isClippedStartMonth =
        sanitizedStart != null && month.dateIso == startMonthIso && !sanitizedStart.endsWith("-01")
      !isIncompleteCurrentMonth && !isClippedEndMonth && !isClippedStartMonth
    }
  val operationalMonths =
    if (sanitizedStart == null) filterOperationalMonths(closedMonths) else closedMonths
  val worstMonth =
    (operationalMonths.ifEmpty { closedMonths.ifEmpty { activeMonths } }).minByOrNull { it.totalKwh }

  val bestYear = activeYears.maxByOrNull { it.totalKwh }

  val recentAvgSource = operationalDays.ifEmpty { closedDays.ifEmpty { activeDays } }
  val recentAvgSample = recentAvgSource.takeLast(30)
  val recent30DaysAvgKwh =
    if (recentAvgSample.isNotEmpty()) {
      recentAvgSample.sumOf { it.totalKwh } / recentAvgSample.size
    } else {
      null
    }

  val lifetimeTotalKwh =
    when {
      activeYears.isNotEmpty() -> activeYears.sumOf { it.totalKwh }
      activeMonths.isNotEmpty() -> activeMonths.sumOf { it.totalKwh }
      else -> activeDays.sumOf { it.totalKwh }
    }

  return SolarGenerationInsights(
    bestDay = bestDay,
    worstDay = worstDay,
    bestMonth = bestMonth,
    worstMonth = worstMonth,
    bestYear = bestYear,
    recent30DaysAvgKwh = recent30DaysAvgKwh,
    lifetimeTotalKwh = lifetimeTotalKwh,
    activeDaysCount = activeDays.size,
    activeMonthsCount = activeMonths.size,
  )
}

private fun isLastDayOfMonth(dateIso: String): Boolean {
  val parts = dateIso.split("-")
  if (parts.size != 3) return false
  val year = parts[0].toIntOrNull() ?: return false
  val month = parts[1].toIntOrNull() ?: return false
  val day = parts[2].toIntOrNull() ?: return false
  val cal =
    Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
      clear()
      set(year, month - 1, 1)
    }
  return day == cal.getActualMaximum(Calendar.DAY_OF_MONTH)
}

private fun filterOperationalDays(closedDays: List<EnergyPeriodEntity>): List<EnergyPeriodEntity> {
  if (closedDays.size < 7) return closedDays

  val medianKwh = medianOf(closedDays.map { it.totalKwh })
  if (medianKwh <= 0.1) return closedDays

  // 1. Detect pre-homologation test bursts in the first 30 days followed by >= 2 inactive days
  val firstEpochDay = parseEpochDays(closedDays.first().dateIso)
  var startIndex = 0
  if (firstEpochDay != null) {
    for (i in 0 until closedDays.lastIndex) {
      val currDay = parseEpochDays(closedDays[i].dateIso) ?: continue
      if (currDay - firstEpochDay > 30L) break
      val nextDay = parseEpochDays(closedDays[i + 1].dateIso) ?: continue
      val inactiveGapDays = nextDay - currDay - 1L
      if (inactiveGapDays >= 2L && closedDays[i].totalKwh < medianKwh * 0.75) {
        startIndex = i + 1
      }
    }
  }

  // 2. Skip partial commissioning day(s) right at operational start (< 50% of typical daily yield)
  var skippedCommissioning = 0
  while (
    startIndex < closedDays.lastIndex &&
      skippedCommissioning < 2 &&
      closedDays[startIndex].totalKwh < medianKwh * 0.50
  ) {
    startIndex++
    skippedCommissioning++
  }

  val afterStartup = closedDays.subList(startIndex, closedDays.size)

  // 3. Exclude extreme single-hour outage/inverter-reboot blips (< 5% of typical daily median)
  val withoutOutageBlips = afterStartup.filter { it.totalKwh >= medianKwh * 0.05 }
  return if (withoutOutageBlips.size >= 5) withoutOutageBlips else afterStartup
}

private fun filterOperationalMonths(closedMonths: List<EnergyPeriodEntity>): List<EnergyPeriodEntity> {
  if (closedMonths.size < 3) return closedMonths

  val medianKwh = medianOf(closedMonths.map { it.totalKwh })
  if (medianKwh <= 0.1) return closedMonths

  var startIndex = 0
  var skippedStartupMonths = 0
  while (
    startIndex < closedMonths.lastIndex &&
      skippedStartupMonths < 2 &&
      closedMonths[startIndex].totalKwh < medianKwh * 0.60
  ) {
    startIndex++
    skippedStartupMonths++
  }
  return closedMonths.subList(startIndex, closedMonths.size)
}

private fun medianOf(values: List<Double>): Double {
  if (values.isEmpty()) return 0.0
  val sorted = values.sorted()
  val mid = sorted.size / 2
  return if (sorted.size % 2 == 0) {
    (sorted[mid - 1] + sorted[mid]) / 2.0
  } else {
    sorted[mid]
  }
}

private fun parseEpochDays(dateIso: String): Long? {
  return runCatching {
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
      timeZone = TimeZone.getTimeZone("UTC")
    }
    val parsed = sdf.parse(dateIso) ?: return null
    parsed.time / (24L * 60L * 60L * 1000L)
  }.getOrNull()
}

@Composable
fun SolarInsightsSection(
  dailyPeriods: List<EnergyPeriodEntity>,
  monthlyPeriods: List<EnergyPeriodEntity>,
  yearlyPeriods: List<EnergyPeriodEntity>,
  insightsDateRange: InsightsDateRange,
  hasCredentials: Boolean,
  onOpenSettings: () -> Unit,
  onSyncHistory: () -> Unit,
  onSaveInsightsDateRange: (InsightsDateRange) -> Unit,
  modifier: Modifier = Modifier,
) {
  val todayIso = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
  val currentMonthIso = remember { SimpleDateFormat("yyyy-MM", Locale.US).format(Date()) }
  var showRangeDialog by remember { mutableStateOf(false) }

  val insights =
    remember(dailyPeriods, monthlyPeriods, yearlyPeriods, insightsDateRange, todayIso, currentMonthIso) {
      computeSolarInsights(
        dailyPeriods = dailyPeriods,
        monthlyPeriods = monthlyPeriods,
        yearlyPeriods = yearlyPeriods,
        dateRange = insightsDateRange,
        todayIso = todayIso,
        currentMonthIso = currentMonthIso,
      )
    }

  val hasAnyLocalData =
    dailyPeriods.isNotEmpty() || monthlyPeriods.isNotEmpty() || yearlyPeriods.isNotEmpty()

  Column(modifier = modifier.fillMaxWidth().testTag("solar_insights_section")) {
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
          imageVector = Icons.Outlined.Insights,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
        )
        Text(
          text = stringResource(R.string.insights_section_title),
          style = MaterialTheme.typography.titleLarge,
          color = MaterialTheme.colorScheme.onBackground,
        )
      }
      if (insights != null && (insights.activeDaysCount > 0 || insights.activeMonthsCount > 0)) {
        Text(
          text = "${insights.activeDaysCount} dias · ${insights.activeMonthsCount} meses",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    Spacer(modifier = Modifier.height(10.dp))

    Surface(
      shape = MaterialTheme.shapes.medium,
      color =
        if (insightsDateRange.isCustom) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerLow,
      contentColor =
        if (insightsDateRange.isCustom) MaterialTheme.colorScheme.onPrimaryContainer
        else MaterialTheme.colorScheme.onSurfaceVariant,
      border =
        BorderStroke(
          1.dp,
          if (insightsDateRange.isCustom) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
          else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        ),
      modifier =
        Modifier.fillMaxWidth()
          .minimumInteractiveComponentSize()
          .clickable { showRangeDialog = true }
          .testTag("insights_period_button"),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(
            imageVector = Icons.Rounded.DateRange,
            contentDescription = null,
            tint =
              if (insightsDateRange.isCustom) MaterialTheme.colorScheme.primary
              else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = "Período: ${formatInsightsRangeSummary(insightsDateRange, todayIso)}",
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Text(
            text = "Alterar",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.primary,
          )
          Icon(
            imageVector = Icons.Rounded.Edit,
            contentDescription = "Alterar período dos insights",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(15.dp),
          )
        }
      }
    }

    Spacer(modifier = Modifier.height(12.dp))

    if (insights == null) {
      EmptyInsightsCard(
        hasCredentials = hasCredentials,
        isCustomFilteredEmpty = insightsDateRange.isCustom && hasAnyLocalData,
        onOpenSettings = onOpenSettings,
        onSyncHistory = onSyncHistory,
        onResetDateRange = { onSaveInsightsDateRange(InsightsDateRange()) },
      )
    } else {
      val positiveColor = MaterialTheme.colorScheme.tertiary
      val positiveContainer = MaterialTheme.colorScheme.tertiaryContainer
      val lowColor = MaterialTheme.colorScheme.error
      val lowContainer = MaterialTheme.colorScheme.errorContainer

      BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val twoColumns = maxWidth >= 340.dp
        if (twoColumns) {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              InsightMetricCard(
                label = "Maior geração (dia)",
                period = insights.bestDay,
                granularity = PeriodGranularity.DAY,
                icon = Icons.AutoMirrored.Rounded.TrendingUp,
                accentColor = positiveColor,
                badgeContainerColor = positiveContainer,
                modifier = Modifier.weight(1f).testTag("insight_best_day_card"),
              )
              InsightMetricCard(
                label = "Menor geração (dia)",
                period = insights.worstDay,
                granularity = PeriodGranularity.DAY,
                icon = Icons.AutoMirrored.Rounded.TrendingDown,
                accentColor = lowColor,
                badgeContainerColor = lowContainer,
                modifier = Modifier.weight(1f).testTag("insight_worst_day_card"),
              )
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              InsightMetricCard(
                label = "Maior geração (mês)",
                period = insights.bestMonth,
                granularity = PeriodGranularity.MONTH,
                icon = Icons.Rounded.EmojiEvents,
                accentColor = positiveColor,
                badgeContainerColor = positiveContainer,
                modifier = Modifier.weight(1f).testTag("insight_best_month_card"),
              )
              InsightMetricCard(
                label = "Menor geração (mês)",
                period = insights.worstMonth,
                granularity = PeriodGranularity.MONTH,
                icon = Icons.Rounded.CalendarMonth,
                accentColor = lowColor,
                badgeContainerColor = lowContainer,
                modifier = Modifier.weight(1f).testTag("insight_worst_month_card"),
              )
            }
          }
        } else {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            InsightMetricCard(
              label = "Maior geração (dia)",
              period = insights.bestDay,
              granularity = PeriodGranularity.DAY,
              icon = Icons.AutoMirrored.Rounded.TrendingUp,
              accentColor = positiveColor,
              badgeContainerColor = positiveContainer,
              modifier = Modifier.fillMaxWidth().testTag("insight_best_day_card"),
            )
            InsightMetricCard(
              label = "Menor geração (dia)",
              period = insights.worstDay,
              granularity = PeriodGranularity.DAY,
              icon = Icons.AutoMirrored.Rounded.TrendingDown,
              accentColor = lowColor,
              badgeContainerColor = lowContainer,
              modifier = Modifier.fillMaxWidth().testTag("insight_worst_day_card"),
            )
            InsightMetricCard(
              label = "Maior geração (mês)",
              period = insights.bestMonth,
              granularity = PeriodGranularity.MONTH,
              icon = Icons.Rounded.EmojiEvents,
              accentColor = positiveColor,
              badgeContainerColor = positiveContainer,
              modifier = Modifier.fillMaxWidth().testTag("insight_best_month_card"),
            )
            InsightMetricCard(
              label = "Menor geração (mês)",
              period = insights.worstMonth,
              granularity = PeriodGranularity.MONTH,
              icon = Icons.Rounded.CalendarMonth,
              accentColor = lowColor,
              badgeContainerColor = lowContainer,
              modifier = Modifier.fillMaxWidth().testTag("insight_worst_month_card"),
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      Card(
        modifier = Modifier.fillMaxWidth().testTag("insight_summary_card"),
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
              text = "Média diária (30d)",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
              text =
                insights.recent30DaysAvgKwh?.let { SolarFormatters.formatKwh(it) } ?: "—",
              style =
                MaterialTheme.typography.titleMedium.copy(
                  fontFamily = MonoFontFamily,
                  fontWeight = FontWeight.Bold,
                ),
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }

          Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
            Text(
              text =
                if (insightsDateRange.isCustom) "Total no período"
                else insights.bestYear?.let { "Melhor ano (${it.dateIso})" } ?: "Acumulado histórico",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
              text =
                SolarFormatters.formatKwh(
                  if (insightsDateRange.isCustom) insights.lifetimeTotalKwh
                  else (insights.bestYear?.totalKwh ?: insights.lifetimeTotalKwh),
                ),
              style =
                MaterialTheme.typography.titleMedium.copy(
                  fontFamily = MonoFontFamily,
                  fontWeight = FontWeight.Bold,
                ),
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }

  if (showRangeDialog) {
    InsightsDateRangeDialog(
      initialRange = insightsDateRange,
      todayIso = todayIso,
      onDismiss = { showRangeDialog = false },
      onConfirm = { newRange ->
        onSaveInsightsDateRange(newRange)
        showRangeDialog = false
      },
    )
  }
}

@Composable
private fun InsightMetricCard(
  label: String,
  period: EnergyPeriodEntity?,
  granularity: PeriodGranularity,
  icon: ImageVector,
  accentColor: Color,
  badgeContainerColor: Color,
  modifier: Modifier = Modifier,
) {
  Card(
    modifier = modifier,
    shape = MaterialTheme.shapes.medium,
    colors =
      CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
      ),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
  ) {
    Column(modifier = Modifier.padding(14.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = label,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        Surface(
          color = badgeContainerColor,
          shape = CircleShape,
        ) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.padding(5.dp).size(15.dp),
          )
        }
      }

      Spacer(modifier = Modifier.height(8.dp))

      if (period == null) {
        Text(
          text = "—",
          style =
            MaterialTheme.typography.titleLarge.copy(
              fontFamily = MonoFontFamily,
              fontWeight = FontWeight.Bold,
            ),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = "Sem dados suficientes",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      } else {
        Text(
          text = SolarFormatters.formatKwh(period.totalKwh),
          style =
            MaterialTheme.typography.titleLarge.copy(
              fontFamily = MonoFontFamily,
              fontWeight = FontWeight.Bold,
            ),
          color = accentColor,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
          text = SolarFormatters.formatPeriodLabel(period.dateIso, granularity),
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
          text =
            "Hoymiles ${SolarFormatters.formatKwh(period.hoymilesKwh)} · HYXI ${SolarFormatters.formatKwh(period.hyxiKwh)}",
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
private fun EmptyInsightsCard(
  hasCredentials: Boolean,
  isCustomFilteredEmpty: Boolean,
  onOpenSettings: () -> Unit,
  onSyncHistory: () -> Unit,
  onResetDateRange: () -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth().testTag("empty_insights_card"),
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
        imageVector = Icons.Outlined.AutoAwesome,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(38.dp),
      )
      Spacer(modifier = Modifier.height(12.dp))
      Text(
        text =
          if (isCustomFilteredEmpty) "Nenhum dado no período selecionado"
          else stringResource(R.string.empty_insights_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Spacer(modifier = Modifier.height(6.dp))
      Text(
        text =
          if (isCustomFilteredEmpty) {
            "Não há geração registrada nesse intervalo de datas. Ajuste o filtro ou restaure todo o histórico."
          } else {
            stringResource(R.string.empty_insights_desc)
          },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(modifier = Modifier.height(16.dp))
      when {
        isCustomFilteredEmpty -> {
          OutlinedButton(
            onClick = onResetDateRange,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("empty_reset_insights_range_button"),
          ) {
            Text(text = "Usar todo o histórico")
          }
        }
        !hasCredentials -> {
          Button(
            onClick = onOpenSettings,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("empty_open_settings_button"),
          ) {
            Text(text = stringResource(R.string.open_settings_cta))
          }
        }
        else -> {
          Button(
            onClick = onSyncHistory,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("empty_sync_insights_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.CloudSync,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text(text = stringResource(R.string.sync_history_cta))
          }
        }
      }
    }
  }
}
