package com.appgrouplab.firstlast.presentation

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.appgrouplab.firstlast.data.GameRepository
import com.appgrouplab.firstlast.data.GameState
import com.appgrouplab.firstlast.data.NotificationPreferences
import com.appgrouplab.firstlast.data.NotificationScheduler
import com.appgrouplab.firstlast.model.FavoriteLeagues
import com.appgrouplab.firstlast.model.Game
import com.appgrouplab.firstlast.model.League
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

    companion object {
        /** Valor de [selectedLeague] para el chip "⭐ Mis ligas". */
        const val MY_LEAGUES = "__mis_ligas__"
        private const val AD_EVERY_N_REFRESHES = 3
        private const val MIN_SPLASH_MS = 800L
        private const val FIRST_AD_DELAY_MS = 3_000L
    }

    private val notificationScheduler   = NotificationScheduler(application)
    private val notificationPreferences = NotificationPreferences(application)

    private val _notificationsEnabled = MutableStateFlow(notificationPreferences.notificationsEnabled)
    val notificationsEnabled: StateFlow<Boolean> = _notificationsEnabled.asStateFlow()

    private val _uiState = MutableStateFlow<GameUiState>(GameUiState.Loading)
    val uiState: StateFlow<GameUiState> = _uiState.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _favoriteLeagues = MutableStateFlow(notificationPreferences.favoriteLeagues)
    /** Ligas de "Mis ligas"; null = todas. */
    val favoriteLeagues: StateFlow<Set<String>?> = _favoriteLeagues.asStateFlow()

    private val _reportedGames = MutableStateFlow(notificationPreferences.reportedGames)
    /** IDs de los partidos que este teléfono ya reportó. */
    val reportedGames: StateFlow<Set<String>> = _reportedGames.asStateFlow()

    private val _allLeagues = MutableStateFlow<List<League>>(emptyList())
    /** Todas las ligas, para elegir "Mis ligas" en Ajustes. */
    val allLeagues: StateFlow<List<League>> = _allLeagues.asStateFlow()

    // null = Todas, MY_LEAGUES = Mis ligas, otro = una liga. Si el usuario eligió
    // sus ligas, la app se abre en "Mis ligas"
    private val _selectedLeague = MutableStateFlow(defaultFilter())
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
        if (enabled) scheduleNotifications() else notificationScheduler.cancelAll()
    }

    /** Marca o desmarca una liga de "Mis ligas" (siempre queda al menos una). */
    fun toggleFavoriteLeague(key: String, checked: Boolean) {
        val all = _allLeagues.value.map { it.key }.toSet()
        val updated = FavoriteLeagues.toggle(_favoriteLeagues.value, all, key, checked)
        if (updated == _favoriteLeagues.value) return
        notificationPreferences.favoriteLeagues = updated
        _favoriteLeagues.value = updated
        // Al elegir ligas se pasa a verlas; si vuelven a ser todas, "Mis ligas" ya no existe
        _selectedLeague.value = defaultFilter()
        if (notificationPreferences.notificationsEnabled) scheduleNotifications()
        publishGames()
    }

    /** "Marcar todas": vuelve a todas las ligas (y una liga nueva entra sola). */
    fun selectAllLeagues() {
        if (_favoriteLeagues.value == null) return
        notificationPreferences.favoriteLeagues = null
        _favoriteLeagues.value = null
        _selectedLeague.value = defaultFilter()
        if (notificationPreferences.notificationsEnabled) scheduleNotifications()
        publishGames()
    }

    /** Reporta el partido como errado (una vez por teléfono); el administrador decide si ocultarlo. */
    fun reportGame(game: Game, comment: String) {
        if (game.id in _reportedGames.value) return
        val app = getApplication<Application>()
        val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull()
        repository.reportGame(game.id, comment, version)
        // Se guardan solo los partidos de los últimos días: los viejos ya no se ven
        val visible = (allGames + allResults).map { it.id }.toSet()
        val updated = _reportedGames.value.filter { it in visible }.toSet() + game.id
        notificationPreferences.reportedGames = updated
        _reportedGames.value = updated
    }

    private fun defaultFilter(): String? = if (_favoriteLeagues.value != null) MY_LEAGUES else null

    private fun isFavorite(game: Game) = FavoriteLeagues.contains(_favoriteLeagues.value, game.league.key)

    /** Avisos solo de los partidos de "Mis ligas". */
    private fun scheduleNotifications() = notificationScheduler.scheduleAll(allGames.filter(::isFavorite))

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
                    if (state.allLeagues.isNotEmpty()) _allLeagues.value = state.allLeagues
                    if (notificationPreferences.notificationsEnabled) scheduleNotifications()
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
        // Si la liga elegida ya no tiene partidos (o "Mis ligas" ya no aplica), vuelve al inicial
        val key = when (val current = _selectedLeague.value) {
            null       -> null   // "Todas", elegido por el usuario
            MY_LEAGUES -> MY_LEAGUES.takeIf { _favoriteLeagues.value != null }
            else       -> current.takeIf { leagues.any { it.key == current } } ?: defaultFilter()
        }
        _selectedLeague.value = key
        fun List<Game>.ofLeague() = when (key) {
            null       -> this
            MY_LEAGUES -> filter(::isFavorite)
            else       -> filter { it.league.key == key }
        }
        val games = allGames.ofLeague()
        val results = allResults.ofLeague()
        _uiState.value = GameUiState.Success(
            games   = games,
            results = results,
            leagues = leagues,
            hasMyLeagues = _favoriteLeagues.value != null,
            // Lo que "Mis ligas" deja fuera, para ofrecer "Ver todas las ligas"
            hiddenUpcoming = if (key == MY_LEAGUES) allGames.size - games.size else 0,
            hiddenResults  = if (key == MY_LEAGUES) allResults.size - results.size else 0
        )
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
