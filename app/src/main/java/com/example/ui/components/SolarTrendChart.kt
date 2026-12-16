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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.PeriodGranularity
import com.example.ui.IntradayPowerPoint
import com.example.ui.IntradayPowerSeries
import com.example.ui.theme.HyxiCyan
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SolarAmber

internal fun buildIntradayXAxisLabels(points: List<IntradayPowerPoint>): List<String> {
  if (points.isEmpty()) return emptyList()
  if (points.size <= 4) return points.map { it.timeLabel }
  val last = points.lastIndex
  val indices = listOf(0, last / 4, last / 2, (last * 3) / 4, last).distinct()
  return indices.map { points[it].timeLabel }
}

@Composable
fun SolarTrendChartCard(
  intradayPower: IntradayPowerSeries,
  isRefreshing: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val points = intradayPower.points
  val highlightColor = MaterialTheme.colorScheme.primary
  val xAxisLabels = remember(points) { buildIntradayXAxisLabels(points) }

  var selectedIndex by remember(intradayPower.dateIso, intradayPower.updatedAtMillis) {
    mutableStateOf<Int?>(null)
  }
  val selectedPoint =
    remember(points, selectedIndex) {
      selectedIndex?.let { idx -> points.getOrNull(idx) }
    }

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
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.chart_section_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          val dateSuffix =
            if (intradayPower.dateIso.isNotBlank()) {
              " · ${SolarFormatters.formatPeriodLabel(intradayPower.dateIso, PeriodGranularity.DAY)}"
            } else {
              ""
            }
          Text(
            text = "Contribuição horária no total$dateSuffix",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        if (points.isNotEmpty()) {
          val maxW = points.maxOf { it.totalPowerW }
          Text(
            text = "Pico ${SolarFormatters.formatWatts(maxW)}",
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      if (points.size < 2) {
        Text(
          text =
            if (isRefreshing) {
              "Carregando curva horária de hoje…"
            } else {
              "A produção diária por hora será exibida após atualizar as usinas."
            },
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(vertical = 12.dp),
        )
      } else {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            ChartLegendItem(color = SolarAmber, label = "Hoymiles")
            ChartLegendItem(color = HyxiCyan, label = "HYXI")
          }
          Text(
            text = "Área total empilhada",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Surface(
          color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.55f),
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Canvas(
            modifier =
              Modifier.fillMaxWidth()
                .height(160.dp)
                .padding(horizontal = 4.dp, vertical = 6.dp)
                .testTag("intraday_power_stacked_chart")
                .pointerInput(points) {
                  detectTapGestures { offset ->
                    if (points.isNotEmpty() && size.width > 0) {
                      val idx =
                        ((offset.x / size.width.toFloat()) * (points.size - 1))
                          .let { kotlin.math.round(it).toInt() }
                          .coerceIn(0, points.lastIndex)
                      selectedIndex = if (selectedIndex == idx) null else idx
                    }
                  }
                }
                .pointerInput(points) {
                  detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    if (points.isNotEmpty() && size.width > 0) {
                      val idx =
                        ((change.position.x / size.width.toFloat()) * (points.size - 1))
                          .let { kotlin.math.round(it).toInt() }
                          .coerceIn(0, points.lastIndex)
                      selectedIndex = idx
                    }
                  }
                },
          ) {
            val w = size.width
            val h = size.height
            val topPad = 8.dp.toPx()
            val bottomPad = 4.dp.toPx()
            val usableHeight = (h - topPad - bottomPad).coerceAtLeast(1f)
            val baseBottom = topPad + usableHeight

            val maxVal = points.maxOf { it.totalPowerW }.coerceAtLeast(100.0)

            fun buildOffsets(valueSelector: (IntradayPowerPoint) -> Double): List<Offset> {
              return points.mapIndexed { index, pt ->
                val x = (index.toFloat() / (points.size - 1).toFloat()) * w
                val normalizedY = (valueSelector(pt) / maxVal).toFloat().coerceIn(0f, 1f)
                val y = topPad + usableHeight * (1f - normalizedY)
                Offset(x, y)
              }
            }

            // Hoymiles forms the bottom fill; HYXI sits directly on top so upper edge == Total
            val hoymilesOffsets = buildOffsets { it.hoymilesPowerW }
            val totalOffsets = buildOffsets { it.totalPowerW }

            val hoymilesFillPath =
              Path().apply {
                moveTo(hoymilesOffsets.first().x, baseBottom)
                lineTo(hoymilesOffsets.first().x, hoymilesOffsets.first().y)
                for (i in 1 until hoymilesOffsets.size) {
                  val prev = hoymilesOffsets[i - 1]
                  val curr = hoymilesOffsets[i]
                  val midX = (prev.x + curr.x) / 2f
                  cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
                }
                lineTo(hoymilesOffsets.last().x, baseBottom)
                close()
              }

            val hyxiStackedFillPath =
              Path().apply {
                moveTo(totalOffsets.first().x, totalOffsets.first().y)
                for (i in 1 until totalOffsets.size) {
                  val prev = totalOffsets[i - 1]
                  val curr = totalOffsets[i]
                  val midX = (prev.x + curr.x) / 2f
                  cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
                }
                lineTo(hoymilesOffsets.last().x, hoymilesOffsets.last().y)
                for (i in hoymilesOffsets.lastIndex downTo 1) {
                  val curr = hoymilesOffsets[i]
                  val prev = hoymilesOffsets[i - 1]
                  val midX = (prev.x + curr.x) / 2f
                  cubicTo(midX, curr.y, midX, prev.y, prev.x, prev.y)
                }
                close()
              }

            if (points.any { it.hyxiPowerW > 0.0 }) {
              drawPath(
                path = hyxiStackedFillPath,
                brush =
                  Brush.verticalGradient(
                    colors = listOf(HyxiCyan.copy(alpha = 0.94f), HyxiCyan.copy(alpha = 0.70f)),
                    startY = topPad,
                    endY = baseBottom,
                  ),
              )
            }

            if (points.any { it.hoymilesPowerW > 0.0 }) {
              drawPath(
                path = hoymilesFillPath,
                brush =
                  Brush.verticalGradient(
                    colors = listOf(SolarAmber.copy(alpha = 0.92f), SolarAmber.copy(alpha = 0.62f)),
                    startY = topPad,
                    endY = baseBottom,
                  ),
              )
            }

            val activeIdx = selectedIndex?.takeIf { it in totalOffsets.indices }
            if (activeIdx != null) {
              val activePt = totalOffsets[activeIdx]
              val bandWidth = 10.dp.toPx()
              val bandLeft = (activePt.x - bandWidth / 2f).coerceIn(0f, (w - bandWidth).coerceAtLeast(0f))
              drawRoundRect(
                color = highlightColor.copy(alpha = 0.16f),
                topLeft = Offset(bandLeft, topPad),
                size = Size(bandWidth, usableHeight),
                cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
              )
              if (points[activeIdx].hoymilesPowerW > 0.0) {
                drawCircle(
                  color = SolarAmber,
                  radius = 4.5.dp.toPx(),
                  center = hoymilesOffsets[activeIdx],
                )
              }
              if (points[activeIdx].hyxiPowerW > 0.0) {
                drawCircle(
                  color = HyxiCyan,
                  radius = 4.5.dp.toPx(),
                  center = activePt,
                )
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
          modifier = Modifier.fillMaxWidth().testTag("intraday_x_axis_labels"),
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
          targetState = selectedPoint,
          label = "intraday_selected_point",
        ) { pt ->
          if (pt != null) {
            val totalW = pt.totalPowerW.coerceAtLeast(0.0)
            val hPct =
              if (totalW > 0.01) ((pt.hoymilesPowerW / totalW) * 100.0).toInt().coerceIn(0, 100)
              else 0
            val xPct = if (totalW > 0.01) (100 - hPct).coerceIn(0, 100) else 0

            Surface(
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
              shape = MaterialTheme.shapes.medium,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
              modifier = Modifier.fillMaxWidth().testTag("selected_intraday_detail_card"),
            ) {
              Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = "${pt.timeLabel} · Total ${SolarFormatters.formatWatts(totalW)}",
                    style =
                      MaterialTheme.typography.labelLarge.copy(
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                      ),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                  )
                  IconButton(
                    onClick = { selectedIndex = null },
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

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  IntradaySourcePill(
                    label = "Hoymiles ($hPct%)",
                    watts = pt.hoymilesPowerW,
                    accentColor = SolarAmber,
                    modifier = Modifier.weight(1f),
                  )
                  IntradaySourcePill(
                    label = "HYXI ($xPct%)",
                    watts = pt.hyxiPowerW,
                    accentColor = HyxiCyan,
                    modifier = Modifier.weight(1f),
                  )
                }
              }
            }
          } else {
            Surface(
              color = MaterialTheme.colorScheme.surfaceContainer,
              shape = MaterialTheme.shapes.small,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.TouchApp,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = "Toque ou deslize no gráfico para ver a contribuição por hora.",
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
private fun IntradaySourcePill(
  label: String,
  watts: Double,
  accentColor: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceContainer,
    shape = MaterialTheme.shapes.small,
    modifier = modifier,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(accentColor))
      Column {
        Text(
          text = label,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = SolarFormatters.formatWatts(watts),
          style =
            MaterialTheme.typography.labelMedium.copy(
              fontFamily = MonoFontFamily,
              fontWeight = FontWeight.SemiBold,
            ),
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
private fun ChartLegendItem(color: Color, label: String) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}
