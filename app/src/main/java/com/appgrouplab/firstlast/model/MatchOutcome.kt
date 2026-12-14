package com.appgrouplab.firstlast.model

/**
 * Cómo le fue al de abajo de la tabla (posiciones del día en que se publicó el partido).
 * Lo que hace interesante un "primeros contra últimos" es si el de abajo da el golpe.
 */
enum class MatchOutcome {
    /** Ganó el de abajo. */
    UPSET,
    /** Empate: el de abajo resistió. */
    HELD,
    /** Ganó el de arriba, como se esperaba. */
    EXPECTED;

    companion object {
        fun of(game: Game): MatchOutcome? {
            val score = game.score ?: return null
            val homeIsBottom = game.home.pos > game.away.pos
            val bottomGoals = if (homeIsBottom) score.home else score.away
            val topGoals    = if (homeIsBottom) score.away else score.home
            return when {
                bottomGoals > topGoals -> UPSET
                bottomGoals == topGoals -> HELD
                else -> EXPECTED
            }
        }
    }
}
