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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.appgrouplab.firstlast.data.GameRepository
import com.appgrouplab.firstlast.model.Game
import com.appgrouplab.firstlast.model.MatchOutcome
import com.appgrouplab.firstlast.model.TeamEntry
import com.appgrouplab.firstlast.model.TeamStats
import com.appgrouplab.firstlast.model.ZoneLabel
import com.appgrouplab.firstlast.ui.theme.LocalFirstLastColors
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val SPANISH = Locale.forLanguageTag("es-ES")
private val DAY = DateTimeFormatter.ofPattern("EEE d/MM", SPANISH)
private val TIME = DateTimeFormatter.ofPattern("HH:mm")

/**
 * Ficha del duelo en un panel desde abajo. Cada parte se muestra solo si hay datos:
 * un partido sin la foto de la tabla (publicado antes, o con tabla manual) muestra
 * solo el encabezado y la distancia en puestos.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MatchDetailSheet(
    game: Game,
    onDismiss: () -> Unit,
    /** Si este teléfono ya reportó el partido: se muestra el agradecimiento en vez del enlace. */
    reported: Boolean = false,
    /** Envía el reporte "partido errado" con un comentario opcional; null oculta el enlace. */
    onReport: ((comment: String) -> Unit)? = null
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val home = game.homeStats
            val away = game.awayStats
            HeaderCard(game)
            SummaryCard(game)
            if (home != null && away != null) {
                StatsCard(home, away)
            }
            StakesCard(game)
            Text(
                text = if (home != null && away != null) "Datos de la tabla del día en que se publicó el partido."
                       else "No tenemos el detalle de la tabla de este partido; solo sus posiciones.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (onReport != null) ReportSection(game, reported, onReport)
        }
    }
}

/** Enlace "Reportar este partido" con su confirmación; tras enviar, solo un agradecimiento. */
@Composable
private fun ReportSection(game: Game, reported: Boolean, onReport: (String) -> Unit) {
    var showDialog by rememberSaveable(game.id) { mutableStateOf(false) }
    var sentHere by rememberSaveable(game.id) { mutableStateOf(false) }
    val sent = reported || sentHere

    HorizontalDivider()
    if (sent) {
        Text(
            text = "✅ ¡Gracias! Revisaremos este partido.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    } else {
        TextButton(
            onClick = { showDialog = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "🚩 Reportar este partido como errado",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (showDialog) {
        var comment by rememberSaveable(game.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("¿Reportar este partido?", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "${game.home.name} vs ${game.away.name} · ${game.league.name}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Úsalo si el partido no existe, no corresponde o no es entre primeros y últimos. " +
                            "Lo revisaremos y, si está errado, dejará de mostrarse.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = comment,
                        onValueChange = { comment = it.take(GameRepository.MAX_REPORT_COMMENT) },
                        label = { Text("¿Qué está mal? (opcional)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Las posiciones son las del día en que se publicó el partido.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onReport(comment.trim())
                    showDialog = false
                    sentHere = true
                }) { Text("Enviar", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun SectionCard(content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) { content() }
    }
}

@Composable
private fun HeaderCard(game: Game) {
    val whenText = remember(game.kickoff) {
        val zone = ZoneId.systemDefault()
        val at = game.kickoff.atZone(zone)
        val today = LocalDate.now(zone)
        val day = when (at.toLocalDate()) {
            today -> "Hoy"
            today.plusDays(1) -> "Mañana"
            today.minusDays(1) -> "Ayer"
            else -> at.format(DAY)
        }
        "$day ${at.format(TIME)}"
    }
    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (game.league.logoUrl != null) {
                TeamLogo(url = game.league.logoUrl, name = game.league.name, size = 18.dp)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = "${game.league.name} · $whenText",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TeamHead(game.home, game.topBottomCount, Modifier.weight(1f))
            val score = game.score
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (score != null) "${score.home} - ${score.away}" else "vs",
                    style = if (score != null) MaterialTheme.typography.headlineMedium
                            else MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (score != null) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant
                )
                MatchOutcome.of(game)?.let {
                    Spacer(Modifier.height(6.dp))
                    OutcomeBadge(it)
                }
            }
            TeamHead(game.away, game.topBottomCount, Modifier.weight(1f))
        }
        game.venue?.let {
            Text(
                text = "🏟️ $it",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun TeamHead(team: TeamEntry, topBottomCount: Int, modifier: Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        TeamLogo(url = team.logoUrl, name = team.name, size = 56.dp)
        Text(
            text = team.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2
        )
        PositionBadge(position = team.pos, isTop = team.pos <= topBottomCount)
    }
}

/** "Los separan 25 puntos y 19 puestos" (o solo puestos si no hay puntos). */
@Composable
private fun SummaryCard(game: Game) {
    val places = abs(game.home.pos - game.away.pos)
    val home = game.homeStats
    val away = game.awayStats
    val text = if (home != null && away != null) {
        val points = abs(home.points - away.points)
        "Los separan $points ${if (points == 1) "punto" else "puntos"} y $places puestos"
    } else {
        "Los separan $places puestos en la tabla"
    }
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = LocalFirstLastColors.current.topContainer)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = LocalFirstLastColors.current.topContent,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        )
    }
}

@Composable
private fun StatsCard(home: TeamStats, away: TeamStats) {
    SectionCard {
        Text("Cómo llegan", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        StatRow("${home.points}", "Puntos", "${away.points}", bold = true)
        StatRow("${home.played}", "Partidos jugados", "${away.played}")
        StatRow("${home.wins}-${home.draws}-${home.losses}", "G - E - P", "${away.wins}-${away.draws}-${away.losses}")
        StatRow("${home.goalsFor}:${home.goalsAgainst}", "Goles", "${away.goalsFor}:${away.goalsAgainst}")
        StatRow(signed(home.goalDifference), "Diferencia", signed(away.goalDifference))
    }
}

private fun signed(n: Int) = if (n > 0) "+$n" else "$n"

@Composable
private fun StatRow(left: String, label: String, right: String, bold: Boolean = false) {
    val weight = if (bold) FontWeight.Bold else FontWeight.SemiBold
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(left, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = weight)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            right, Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium, fontWeight = weight, textAlign = TextAlign.End
        )
    }
}

/** Qué se juega cada uno; solo los equipos con una zona conocida. */
@Composable
private fun StakesCard(game: Game) {
    val rows = listOfNotNull(
        ZoneLabel.of(game.homeStats?.zone)?.let { Triple(game.home, it, game.home.pos <= game.topBottomCount) },
        ZoneLabel.of(game.awayStats?.zone)?.let { Triple(game.away, it, game.away.pos <= game.topBottomCount) }
    )
    if (rows.isEmpty()) return
    val colors = LocalFirstLastColors.current
    SectionCard {
        Text("Qué se juega", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        rows.forEach { (team, zone, isTop) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(team.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = zone,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isTop) colors.topContent else colors.bottomContent,
                    modifier = Modifier
                        .background(if (isTop) colors.topContainer else colors.bottomContainer, RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                )
            }
        }
    }
}
