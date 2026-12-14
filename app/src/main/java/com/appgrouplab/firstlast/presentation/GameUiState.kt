package com.appgrouplab.firstlast.presentation

import com.appgrouplab.firstlast.data.GameError
import com.appgrouplab.firstlast.model.Game
import com.appgrouplab.firstlast.model.League

sealed class GameUiState {
    object Loading : GameUiState()
    data class Success(
        val games: List<Game>,
        /** Partidos ya jugados de los últimos días, el más reciente primero. */
        val results: List<Game>,
        val leagues: List<League>,
        /** El usuario eligió sus ligas: se muestra el chip "⭐ Mis ligas". */
        val hasMyLeagues: Boolean = false,
        /** Partidos de otras ligas que "Mis ligas" deja fuera. */
        val hiddenUpcoming: Int = 0,
        val hiddenResults: Int = 0
    ) : GameUiState()
    data class Error(val error: GameError) : GameUiState()
}
