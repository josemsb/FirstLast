package com.appgrouplab.firstlast.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import com.appgrouplab.firstlast.ui.theme.LocalFirstLastColors
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.appgrouplab.firstlast.model.Game
import com.appgrouplab.firstlast.model.MatchOutcome
import com.appgrouplab.firstlast.model.TeamEntry
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun GameCard(game: Game, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val time = remember(game.kickoff) {
        game.kickoff.atZone(ZoneId.systemDefault()).format(TIME_FORMAT)
    }
    val outcome = remember(game) { MatchOutcome.of(game) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClickLabel = "Ver detalle", onClick = onClick) else Modifier),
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
                if (outcome != null) {
                    OutcomeBadge(outcome)
                } else {
                    Text(
                        text = time,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                TeamColumn(game.home, game.topBottomCount, Modifier.weight(1f))
                val score = game.score
                if (score != null) {
                    Text(
                        text = "${score.home} - ${score.away}",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .semantics {
                                contentDescription = "${game.home.name} ${score.home}, ${game.away.name} ${score.away}"
                            }
                    )
                } else {
                    Text(
                        text = "vs",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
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
internal fun PositionBadge(position: Int, isTop: Boolean) {
    val (container, content) =
        if (isTop) LocalFirstLastColors.current.topContainer to LocalFirstLastColors.current.topContent else LocalFirstLastColors.current.bottomContainer to LocalFirstLastColors.current.bottomContent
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

/** Etiqueta del resultado: sorpresa, resistió o cumplió (visto desde el de abajo). */
@Composable
internal fun OutcomeBadge(outcome: MatchOutcome) {
    val colors = LocalFirstLastColors.current
    val (text, container, content) = when (outcome) {
        MatchOutcome.UPSET    -> Triple("😱 Sorpresa", colors.bottomContainer, colors.bottomContent)
        MatchOutcome.HELD     -> Triple("🛡️ Resistió", MaterialTheme.colorScheme.secondaryContainer,
                                        MaterialTheme.colorScheme.onSecondaryContainer)
        MatchOutcome.EXPECTED -> Triple("✅ Cumplió", colors.topContainer, colors.topContent)
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = content,
        modifier = Modifier
            .background(container, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp)
    )
}
