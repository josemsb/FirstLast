package com.appgrouplab.firstlast.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.appgrouplab.firstlast.model.Game
import com.appgrouplab.firstlast.model.TeamEntry
import com.appgrouplab.firstlast.ui.theme.BottomTeamContainer
import com.appgrouplab.firstlast.ui.theme.BottomTeamContent
import com.appgrouplab.firstlast.ui.theme.GreenFistLast
import com.appgrouplab.firstlast.ui.theme.TopTeamContainer
import com.appgrouplab.firstlast.ui.theme.TopTeamContent
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun GameCard(game: Game, modifier: Modifier = Modifier) {
    val time = remember(game.kickoff) {
        game.kickoff.atZone(ZoneId.systemDefault()).format(TIME_FORMAT)
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
            // Liga a la izquierda, hora a la derecha
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (game.league.logoUrl != null) {
                    TeamLogo(url = game.league.logoUrl, name = game.league.name, size = 18.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = game.league.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = time,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = GreenFistLast
                )
            }

            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                TeamColumn(game.home, game.topBottomCount, Modifier.weight(1f))
                Text(
                    text = "vs",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                TeamColumn(game.away, game.topBottomCount, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun TeamColumn(team: TeamEntry, topBottomCount: Int, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        TeamLogo(url = team.logoUrl, name = team.name, size = 44.dp)
        Text(
            text = team.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            minLines = 2
        )
        PositionBadge(position = team.pos, isTop = team.pos <= topBottomCount)
    }
}

/** Puesto en la tabla: verde si es de los primeros, rojo si es de los últimos. */
@Composable
private fun PositionBadge(position: Int, isTop: Boolean) {
    val (container, content) =
        if (isTop) TopTeamContainer to TopTeamContent else BottomTeamContainer to BottomTeamContent
    val description = if (isTop) "Puesto $position, parte alta de la tabla"
                      else "Puesto $position, parte baja de la tabla"
    Text(
        text = "${position}.º",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = content,
        modifier = Modifier
            .background(container, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .semantics { contentDescription = description }
    )
}
