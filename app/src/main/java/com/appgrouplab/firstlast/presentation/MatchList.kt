package com.appgrouplab.firstlast.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.appgrouplab.firstlast.model.Game
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SPANISH = Locale.forLanguageTag("es-ES")
private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", SPANISH)

/**
 * Próximos partidos agrupados por día y, debajo, los resultados de los últimos días
 * (el día más reciente primero), con encabezado fijo por fecha.
 * Si no hay próximos, arriba va un aviso corto y al final [emptyExtra] (p. ej. el anuncio nativo).
 */
@Composable
fun MatchList(
    games: List<Game>,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    results: List<Game> = emptyList(),
    emptyExtra: @Composable () -> Unit = {}
) {
    val zone = ZoneId.systemDefault()
    val byDay = remember(games) {
        games.groupBy { it.kickoff.atZone(zone).toLocalDate() }.toSortedMap()
    }
    val resultsByDay = remember(results) {
        results.groupBy { it.kickoff.atZone(zone).toLocalDate() }.toSortedMap(compareByDescending { it })
    }
    val today = LocalDate.now(zone)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (games.isEmpty()) {
            item(key = "no_upcoming") { NoUpcomingNotice() }
        }
        byDay.forEach { (day, dayGames) ->
            stickyHeader(key = "day_$day") {
                DayHeader(day, today)
            }
            items(dayGames, key = { it.id }) { game ->
                GameCard(game = game)
            }
        }
        if (resultsByDay.isNotEmpty()) {
            item(key = "results_title") { ResultsTitle() }
        }
        resultsByDay.forEach { (day, dayGames) ->
            stickyHeader(key = "result_day_$day") {
                DayHeader(day, today)
            }
            items(dayGames, key = { "result_${it.id}" }) { game ->
                GameCard(game = game)
            }
        }
        if (games.isEmpty()) {
            item(key = "no_upcoming_extra") { emptyExtra() }
        }
    }
}

@Composable
private fun ResultsTitle() {
    Column(Modifier.padding(top = 16.dp)) {
        Text(
            text = "Resultados",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = "¿El de abajo dio el golpe? Posiciones del día en que se publicó el partido.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun NoUpcomingNotice() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "😴 Sin partidos próximos",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center
        )
        Text(
            text = "Por ahora no hay duelos entre primeros y últimos. Mientras, mira cómo les fue a los de abajo.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun DayHeader(day: LocalDate, today: LocalDate) {
    val date = day.format(DAY_FORMAT).replaceFirstChar { it.titlecase(SPANISH) }
    val title = when (day) {
        today -> "Hoy · $date"
        today.plusDays(1) -> "Mañana · $date"
        today.minusDays(1) -> "Ayer · $date"
        else -> date
    }
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(top = 8.dp, bottom = 4.dp)
    )
}
