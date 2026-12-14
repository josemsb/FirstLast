package com.appgrouplab.firstlast.presentation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.appgrouplab.firstlast.data.GameError
import com.appgrouplab.firstlast.data.GameRepository.Companion.RESULT_DAYS
import com.appgrouplab.firstlast.model.Game
import com.appgrouplab.firstlast.model.MatchOutcome
import com.appgrouplab.firstlast.model.League
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameScreen(viewModel: GameViewModel) {
    val uiState             by viewModel.uiState.collectAsState()
    val selectedLeague      by viewModel.selectedLeague.collectAsState()
    val isRefreshing        by viewModel.isRefreshing.collectAsState()
    val notificationsEnabled by viewModel.notificationsEnabled.collectAsState()
    val favoriteLeagues     by viewModel.favoriteLeagues.collectAsState()
    val allLeagues          by viewModel.allLeagues.collectAsState()
    val reportedGames       by viewModel.reportedGames.collectAsState()
    var showSettings        by rememberSaveable { mutableStateOf(false) }
    var detailGame          by remember { mutableStateOf<Game?>(null) }
    val headerCollapse      = rememberHeaderCollapseState()
    // Siempre se abre en Próximos: si no hay partidos, ahí se explica por qué
    var tab                 by rememberSaveable { mutableStateOf(ListTab.UPCOMING) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .nestedScroll(headerCollapse)
        ) {
            DashboardTopSection(
                collapseFraction = headerCollapse.fraction,
                onSettingsClick  = { showSettings = true }
            )
            when (val state = uiState) {
                is GameUiState.Loading -> LoadingScreen()

                is GameUiState.Success -> {
                    LeagueFilterRow(
                        leagues           = state.leagues,
                        hasMyLeagues      = state.hasMyLeagues,
                        selectedLeagueKey = selectedLeague,
                        onSelect          = { viewModel.setLeagueFilter(it) }
                    )
                    val inMyLeagues = selectedLeague == GameViewModel.MY_LEAGUES
                    ListTabSwitcher(
                        selected = tab,
                        upcoming = state.games.size,
                        upsets   = state.results.count { MatchOutcome.of(it) == MatchOutcome.UPSET },
                        onSelect = { tab = it }
                    )
                    val listPadding = PaddingValues(
                        start  = 16.dp,
                        end    = 16.dp,
                        top    = 0.dp,
                        bottom = 16.dp + WindowInsets.navigationBars
                            .asPaddingValues()
                            .calculateBottomPadding()
                    )
                    PullToRefreshBox(
                        isRefreshing = isRefreshing,
                        onRefresh    = { viewModel.refresh() },
                        modifier     = Modifier.fillMaxSize()
                    ) {
                        when {
                            tab == ListTab.UPCOMING && state.games.isEmpty() -> EmptyMatchesScreen(
                                inMyLeagues   = inMyLeagues,
                                resultsCount  = state.results.size,
                                hiddenCount   = state.hiddenUpcoming,
                                onShowResults = { tab = ListTab.RESULTS },
                                onShowAll     = { viewModel.setLeagueFilter(null) }
                            )
                            tab == ListTab.UPCOMING -> MatchList(
                                games          = state.games,
                                contentPadding = listPadding,
                                onGameClick    = { detailGame = it }
                            )
                            state.results.isEmpty() -> EmptyResultsScreen(
                                hiddenCount = state.hiddenResults,
                                onShowAll   = { viewModel.setLeagueFilter(null) }
                            )
                            else -> MatchList(
                                games          = state.results,
                                contentPadding = listPadding,
                                newestFirst    = true,
                                header         = { ResultsCaption() },
                                onGameClick    = { detailGame = it }
                            )
                        }
                    }
                }

                is GameUiState.Error -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                                tint = MaterialTheme.colorScheme.error
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = when (state.error) {
                                    GameError.NO_CONNECTION -> "Sin conexión a internet"
                                    GameError.SERVER        -> "No se pudieron cargar los partidos"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = when (state.error) {
                                    GameError.NO_CONNECTION -> "Revisa tu conexión y vuelve a intentarlo."
                                    GameError.SERVER        -> "Ocurrió un problema en el servidor. Inténtalo de nuevo en unos minutos."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                            Button(
                                onClick = { viewModel.retry() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary
                                )
                            ) {
                                Text("Reintentar")
                            }
                        }
                    }
                }
            }
        }
        detailGame?.let { game ->
            MatchDetailSheet(
                game      = game,
                onDismiss = { detailGame = null },
                reported  = game.id in reportedGames,
                onReport  = { comment -> viewModel.reportGame(game, comment) }
            )
        }
        // Encima de la lista (sin quitarla): al volver, la lista sigue donde estaba
        if (showSettings) {
            SettingsScreen(
                notificationsEnabled  = notificationsEnabled,
                onToggleNotifications = { viewModel.toggleNotifications(it) },
                leagues         = allLeagues,
                favoriteLeagues = favoriteLeagues,
                onToggleLeague  = { key, checked -> viewModel.toggleFavoriteLeague(key, checked) },
                onSelectAll     = { viewModel.selectAllLeagues() },
                onBack          = { showSettings = false }
            )
        }
    }
}

@Composable
private fun LeagueFilterRow(
    leagues: List<League>,
    hasMyLeagues: Boolean,
    selectedLeagueKey: String?,
    onSelect: (String?) -> Unit
) {
    if (leagues.isEmpty() && !hasMyLeagues) return

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (hasMyLeagues) {
            FilterChip(
                selected = selectedLeagueKey == GameViewModel.MY_LEAGUES,
                onClick  = { onSelect(GameViewModel.MY_LEAGUES) },
                label    = { Text("⭐ Mis ligas") },
                colors   = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor     = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
        FilterChip(
            selected = selectedLeagueKey == null,
            onClick  = { onSelect(null) },
            label    = { Text("Todas") },
            colors   = FilterChipDefaults.filterChipColors(
                selectedContainerColor     = MaterialTheme.colorScheme.primary,
                selectedLabelColor         = MaterialTheme.colorScheme.onPrimary
            )
        )
        leagues.forEach { league ->
            FilterChip(
                selected = selectedLeagueKey == league.key,
                onClick  = { onSelect(if (selectedLeagueKey == league.key) null else league.key) },
                label    = { Text(league.name) },
                colors   = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor     = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    }
}

@Composable
private fun ResultsCaption() {
    Text(
        text = "Últimos $RESULT_DAYS días. ¿El de abajo dio el golpe? Posiciones del día en que se publicó el partido.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun EmptyResultsScreen(hiddenCount: Int, onShowAll: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 36.dp, end = 36.dp, top = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(text = "📋", fontSize = 56.sp)
        Text(
            text = "Sin resultados todavía",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center
        )
        Text(
            text = "Aquí verás cómo terminaron los duelos de los últimos $RESULT_DAYS días. " +
                "Cada resultado aparece a la mañana siguiente del partido.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        ShowAllLeaguesButton(hiddenCount, onShowAll)
    }
}

@Composable
private fun LoadingScreen() = LoadingSkeleton()

@Composable
private fun EmptyMatchesScreen(
    inMyLeagues: Boolean,
    resultsCount: Int,
    hiddenCount: Int,
    onShowResults: () -> Unit,
    onShowAll: () -> Unit
) {
    // Desplazable: así funciona "deslizar para refrescar" y el anuncio
    // no aprieta el mensaje en pantallas chicas
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(start = 36.dp, end = 36.dp, top = 32.dp, bottom = 24.dp)
        ) {
            Text(text = "😴", fontSize = 56.sp)
            Text(
                text = if (inMyLeagues) "Sin partidos en mis ligas" else "Sin partidos próximos",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Buscamos partidos entre los primeros y los últimos de cada tabla y por ahora no hay. Se publican unos días antes de cada fecha.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            ShowAllLeaguesButton(hiddenCount, onShowAll)
            if (resultsCount > 0) {
                OutlinedButton(onClick = onShowResults) {
                    Text("Ver resultados recientes ($resultsCount)")
                }
            }
            Text(
                text = "↓ Desliza hacia abajo para volver a buscar",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                textAlign = TextAlign.Center
            )
        }
        NativeAdCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
}

/** Con "Mis ligas" vacío, invita a ver los partidos de las demás ligas. */
@Composable
private fun ShowAllLeaguesButton(hiddenCount: Int, onShowAll: () -> Unit) {
    if (hiddenCount <= 0) return
    Button(
        onClick = onShowAll,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
    ) {
        Text("Ver todas las ligas ($hiddenCount)")
    }
}
