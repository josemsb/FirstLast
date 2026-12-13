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
import com.appgrouplab.firstlast.ui.theme.GreenFistLast
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SPANISH = Locale.forLanguageTag("es-ES")
private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", SPANISH)

/** Lista de partidos agrupada por día, con encabezado fijo por fecha. */
@Composable
fun MatchList(
    games: List<Game>,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier
) {
    val zone = ZoneId.systemDefault()
    val byDay = remember(games) {
        games.groupBy { it.kickoff.atZone(zone).toLocalDate() }.toSortedMap()
    }
    val today = LocalDate.now(zone)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        byDay.forEach { (day, dayGames) ->
            stickyHeader(key = "day_$day") {
                DayHeader(day, today)
            }
            items(dayGames, key = { it.id }) { game ->
                GameCard(game = game)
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
        else -> date
    }
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = GreenFistLast,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(top = 8.dp, bottom = 4.dp)
    )
}
