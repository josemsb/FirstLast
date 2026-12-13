package com.appgrouplab.firstlast.presentation

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.appgrouplab.firstlast.data.GameRepository
import com.appgrouplab.firstlast.data.GameState
import com.appgrouplab.firstlast.data.NotificationPreferences
import com.appgrouplab.firstlast.data.NotificationScheduler
import com.appgrouplab.firstlast.model.Game
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class GameViewModel(
    application: Application,
    private val repository: GameRepository,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : AndroidViewModel(application) {

    private companion object {
        const val AD_EVERY_N_REFRESHES = 3
        const val MIN_SPLASH_MS = 3_000L
        const val FIRST_AD_DELAY_MS = 3_000L
    }

    private val notificationScheduler   = NotificationScheduler(application)
    private val notificationPreferences = NotificationPreferences(application)

    private val _notificationsEnabled = MutableStateFlow(notificationPreferences.notificationsEnabled)
    val notificationsEnabled: StateFlow<Boolean> = _notificationsEnabled.asStateFlow()

    private val _uiState = MutableStateFlow<GameUiState>(GameUiState.Loading)
    val uiState: StateFlow<GameUiState> = _uiState.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _selectedLeague = MutableStateFlow<String?>(null)
    val selectedLeague: StateFlow<String?> = _selectedLeague.asStateFlow()

    private val _showAd = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val showAd: SharedFlow<Unit> = _showAd.asSharedFlow()

    private var allGames: List<Game> = emptyList()
    private var isFirstLoad = true
    private var refreshCount = 0
    private var loadJob: Job? = null

    init { load(isRefresh = false) }

    fun retry() = load(isRefresh = false)

    fun refresh() = load(isRefresh = true)

    fun setLeagueFilter(leagueKey: String?) {
        _selectedLeague.value = leagueKey
        publishGames()
    }

    fun toggleNotifications(enabled: Boolean) {
        notificationPreferences.notificationsEnabled = enabled
        _notificationsEnabled.value = enabled
        if (enabled) notificationScheduler.scheduleAll(allGames) else notificationScheduler.cancelAll()
    }

    private fun load(isRefresh: Boolean) {
        if (loadJob?.isActive == true) return   // evita cargas simultáneas
        loadJob = viewModelScope.launch(dispatcher) {
            if (isRefresh) _isRefreshing.value = true else _uiState.value = GameUiState.Loading
            val startedAt = System.currentTimeMillis()

            val state = repository.getUpcomingMatches()

            // La pantalla de carga se muestra un mínimo de tiempo (solo en la carga inicial)
            if (!isRefresh) {
                val remaining = MIN_SPLASH_MS - (System.currentTimeMillis() - startedAt)
                if (remaining > 0) delay(remaining)
            }

            when (state) {
                is GameState.Success -> {
                    allGames = state.games.filter(::isTopVsBottom)
                    if (notificationPreferences.notificationsEnabled) {
                        notificationScheduler.scheduleAll(allGames)
                    }
                    publishGames()
                }
                is GameState.Error -> {
                    // Si ya había partidos en pantalla, un refresco fallido no los borra
                    if (!isRefresh || _uiState.value !is GameUiState.Success) {
                        _uiState.value = GameUiState.Error(state.error)
                    }
                }
            }
            _isRefreshing.value = false
            maybeShowAd(isRefresh, state is GameState.Success)
        }
    }

    /** Publica la lista respetando la liga seleccionada. */
    private fun publishGames() {
        val leagues = allGames.map { it.league }.distinctBy { it.key }
        // Si la liga elegida ya no tiene partidos, se vuelve a "Todas"
        val key = _selectedLeague.value?.takeIf { k -> leagues.any { it.key == k } }
        _selectedLeague.value = key
        val visible = if (key == null) allGames else allGames.filter { it.league.key == key }
        _uiState.value = GameUiState.Success(visible, leagues)
    }

    private suspend fun maybeShowAd(isRefresh: Boolean, success: Boolean) {
        if (!success || allGames.isEmpty()) {
            isFirstLoad = false
            return
        }
        if (isRefresh) {
            refreshCount++
            if (refreshCount % AD_EVERY_N_REFRESHES == 0) _showAd.tryEmit(Unit)
        } else if (isFirstLoad) {
            isFirstLoad = false
            delay(FIRST_AD_DELAY_MS)
            _showAd.tryEmit(Unit)
        }
    }

    /** Regla de la app: un equipo del Top 5 contra uno de los 5 últimos de su liga. */
    private fun isTopVsBottom(game: Game): Boolean {
        val bottomStart = game.leagueSize - 4
        if (bottomStart <= 5) return false   // liga demasiado chica: los grupos se solapan
        val h = game.home.pos
        val v = game.away.pos
        return (h in 1..5 && v >= bottomStart) || (v in 1..5 && h >= bottomStart)
    }
}
