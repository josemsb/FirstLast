package com.appgrouplab.firstlast.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.Modifier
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
 * Lista de partidos agrupada por día, con encabezado fijo por fecha.
 * [newestFirst] ordena los días del más reciente al más antiguo (resultados).
 * [header] va arriba de todo, si se pasa.
 */
@Composable
fun MatchList(
    games: List<Game>,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    newestFirst: Boolean = false,
    header: (@Composable () -> Unit)? = null,
    onGameClick: ((Game) -> Unit)? = null
) {
    val zone = ZoneId.systemDefault()
    val byDay = remember(games, newestFirst) {
        games.groupBy { it.kickoff.atZone(zone).toLocalDate() }
            .toSortedMap(if (newestFirst) compareByDescending { it } else naturalOrder())
    }
    val today = LocalDate.now(zone)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (header != null) item(key = "header") { header() }
        byDay.forEach { (day, dayGames) ->
            stickyHeader(key = "day_$day") {
                DayHeader(day, today)
            }
            items(dayGames, key = { it.id }) { game ->
                GameCard(game = game, onClick = onGameClick?.let { { it(game) } })
            }
        }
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
