package com.appgrouplab.firstlast.presentation

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.appgrouplab.firstlast.data.GameRepository
import com.appgrouplab.firstlast.data.GameState
import com.appgrouplab.firstlast.data.NotificationPreferences
import com.appgrouplab.firstlast.data.NotificationScheduler
import com.appgrouplab.firstlast.model.Game
import com.appgrouplab.firstlast.model.TopBottomRule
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
import java.time.LocalDate
import java.time.ZoneId

class GameViewModel(
    application: Application,
    private val repository: GameRepository,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : AndroidViewModel(application) {

    private companion object {
        const val AD_EVERY_N_REFRESHES = 3
        const val MIN_SPLASH_MS = 800L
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

    private var allGames: List<Game> = emptyList()      // próximos
    private var allResults: List<Game> = emptyList()    // ya jugados, con marcador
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

            val state = repository.getMatches()

            // La pantalla de carga se muestra un mínimo de tiempo (solo en la carga inicial)
            if (!isRefresh) {
                val remaining = MIN_SPLASH_MS - (System.currentTimeMillis() - startedAt)
                if (remaining > 0) delay(remaining)
            }

            when (state) {
                is GameState.Success -> {
                    val startOfToday = LocalDate.now(ZoneId.systemDefault())
                        .atStartOfDay(ZoneId.systemDefault()).toInstant()
                    val valid = state.games.filter(::isTopVsBottom)
                    // Próximos: desde hoy y sin marcador. Los de días pasados que aún no
                    // tienen marcador (se registra a la mañana siguiente) no se muestran
                    allGames = valid.filter { it.score == null && !it.kickoff.isBefore(startOfToday) }
                    allResults = valid.filter { it.score != null }.sortedByDescending { it.kickoff }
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
        val leagues = (allGames + allResults).map { it.league }.distinctBy { it.key }
        // Si la liga elegida ya no tiene partidos, se vuelve a "Todas"
        val key = _selectedLeague.value?.takeIf { k -> leagues.any { it.key == k } }
        _selectedLeague.value = key
        fun List<Game>.ofLeague() = if (key == null) this else filter { it.league.key == key }
        _uiState.value = GameUiState.Success(allGames.ofLeague(), allResults.ofLeague(), leagues)
    }

    private fun maybeShowAd(isRefresh: Boolean, success: Boolean) {
        if (!success || allGames.isEmpty()) {
            isFirstLoad = false
            return
        }
        if (isRefresh) {
            refreshCount++
            if (refreshCount % AD_EVERY_N_REFRESHES == 0) _showAd.tryEmit(Unit)
        } else if (isFirstLoad) {
            isFirstLoad = false
            // En una corrutina aparte: así la carga termina ya y un refresco
            // durante la espera no queda descartado por la guarda de loadJob
            viewModelScope.launch {
                delay(FIRST_AD_DELAY_MS)
                _showAd.tryEmit(Unit)
            }
        }
    }

    private fun isTopVsBottom(game: Game): Boolean =
        TopBottomRule.matches(game.home.pos, game.away.pos, game.leagueSize, game.topBottomCount)
}
