package com.example.ui.components

import com.example.data.local.PeriodGranularity
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object SolarFormatters {
  private val ptBrLocale = Locale.forLanguageTag("pt-BR")
  private val monthShortNames =
    listOf("Jan", "Fev", "Mar", "Abr", "Mai", "Jun", "Jul", "Ago", "Set", "Out", "Nov", "Dez")

  fun formatWatts(watts: Double): String {
    val formatter =
      NumberFormat.getNumberInstance(ptBrLocale).apply {
        maximumFractionDigits = 0
        minimumFractionDigits = 0
      }
    return "${formatter.format(watts)} W"
  }

  fun formatKwh(kwh: Double): String {
    val formatter =
      NumberFormat.getNumberInstance(ptBrLocale).apply {
        minimumFractionDigits = 2
        maximumFractionDigits = 2
      }
    return "${formatter.format(kwh)} kWh"
  }

  fun formatTimeOnly(millis: Long): String {
    val sdf = SimpleDateFormat("HH:mm:ss", ptBrLocale)
    return sdf.format(Date(millis))
  }

  fun formatDateTime(millis: Long): String {
    val sdf = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", ptBrLocale)
    return sdf.format(Date(millis))
  }

  fun formatShortDateTime(millis: Long): String {
    val sdf = SimpleDateFormat("dd/MM HH:mm", ptBrLocale)
    return sdf.format(Date(millis))
  }

  fun formatPeriodLabel(dateIso: String, granularity: PeriodGranularity): String {
    return when (granularity) {
      PeriodGranularity.DAY -> {
        val parts = dateIso.split("-")
        if (parts.size == 3) "${parts[2]}/${parts[1]}/${parts[0]}" else dateIso
      }
      PeriodGranularity.MONTH -> {
        val parts = dateIso.split("-")
        val monthIdx = parts.getOrNull(1)?.toIntOrNull()?.minus(1)
        if (parts.size == 2 && monthIdx != null && monthIdx in 0..11) {
          "${monthShortNames[monthIdx]}/${parts[0]}"
        } else {
          dateIso
        }
      }
      PeriodGranularity.YEAR -> dateIso
    }
  }

  fun formatShortPeriodAxisLabel(dateIso: String, granularity: PeriodGranularity): String {
    return when (granularity) {
      PeriodGranularity.DAY -> {
        val parts = dateIso.split("-")
        if (parts.size == 3) "${parts[2]}/${parts[1]}" else dateIso
      }
      PeriodGranularity.MONTH -> {
        val parts = dateIso.split("-")
        val monthIdx = parts.getOrNull(1)?.toIntOrNull()?.minus(1)
        if (monthIdx != null && monthIdx in 0..11) monthShortNames[monthIdx] else dateIso
      }
      PeriodGranularity.YEAR -> dateIso
    }
  }
}
