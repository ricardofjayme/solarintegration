package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.SolarReadingEntity
import com.example.ui.theme.MonoFontFamily

@Composable
fun SolarTrendChartCard(
  readings: List<SolarReadingEntity>,
  modifier: Modifier = Modifier,
) {
  val chartPoints = remember(readings) { readings.take(24).reversed() }
  val lineColor = MaterialTheme.colorScheme.primary
  val secondaryColor = MaterialTheme.colorScheme.secondary
  val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)

  Card(
    modifier = modifier.fillMaxWidth().testTag("solar_trend_chart_card"),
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
        Text(
          text = stringResource(R.string.chart_section_title),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        if (chartPoints.isNotEmpty()) {
          val maxKwh = chartPoints.maxOf { it.totalEnergyTodayKwh }
          Text(
            text = "Máx ${SolarFormatters.formatKwh(maxKwh)}",
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }

      Spacer(modifier = Modifier.height(14.dp))

      if (chartPoints.size < 2) {
        Text(
          text =
            if (chartPoints.isEmpty()) {
              "O gráfico de evolução será exibido após as primeiras leituras."
            } else {
              "Leitura inicial registrada (${SolarFormatters.formatKwh(chartPoints.first().totalEnergyTodayKwh)}). Atualize novamente para traçar a curva."
            },
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(vertical = 12.dp),
        )
      } else {
        Canvas(
          modifier = Modifier.fillMaxWidth().height(132.dp),
        ) {
          val w = size.width
          val h = size.height
          val topPad = 12.dp.toPx()
          val bottomPad = 12.dp.toPx()
          val usableHeight = (h - topPad - bottomPad).coerceAtLeast(1f)

          // Horizontal reference grid lines
          for (step in 0..2) {
            val y = topPad + (usableHeight * step / 2f)
            drawLine(
              color = gridColor,
              start = Offset(0f, y),
              end = Offset(w, y),
              strokeWidth = 1.dp.toPx(),
            )
          }

          val minVal = chartPoints.minOf { it.totalEnergyTodayKwh }
          val maxVal = chartPoints.maxOf { it.totalEnergyTodayKwh }
          val span = (maxVal - minVal).takeIf { it > 0.001 } ?: 1.0

          val points =
            chartPoints.mapIndexed { index, reading ->
              val x = (index.toFloat() / (chartPoints.size - 1).toFloat()) * w
              val normalizedY = ((reading.totalEnergyTodayKwh - minVal) / span).toFloat()
              val y = topPad + usableHeight * (1f - normalizedY)
              Offset(x, y)
            }

          val linePath = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 1 until points.size) {
              val prev = points[i - 1]
              val curr = points[i]
              val midX = (prev.x + curr.x) / 2f
              cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
            }
          }

          val fillPath =
            Path().apply {
              addPath(linePath)
              lineTo(points.last().x, h)
              lineTo(points.first().x, h)
              close()
            }

          drawPath(
            path = fillPath,
            brush =
              Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = 0.30f), secondaryColor.copy(alpha = 0.02f)),
                startY = topPad,
                endY = h,
              ),
          )

          drawPath(
            path = linePath,
            brush = Brush.horizontalGradient(colors = listOf(secondaryColor, lineColor)),
            style =
              Stroke(
                width = 3.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
              ),
          )

          points.forEachIndexed { idx, pt ->
            val radius = if (idx == points.lastIndex) 5.dp.toPx() else 3.dp.toPx()
            drawCircle(
              color = if (idx == points.lastIndex) lineColor else secondaryColor,
              radius = radius,
              center = pt,
            )
          }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = SolarFormatters.formatShortDateTime(chartPoints.first().timestampMillis),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = "${chartPoints.size} amostras",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = SolarFormatters.formatShortDateTime(chartPoints.last().timestampMillis),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}
