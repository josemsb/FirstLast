package com.appgrouplab.firstlast.model

import java.time.Instant

data class Game(
    val id: String = "",
    val league: League = League(),
    val home: TeamEntry = TeamEntry(),
    val away: TeamEntry = TeamEntry(),
    val kickoff: Instant = Instant.EPOCH,
    val leagueSize: Int = 20,
    /** Cuántos equipos cuentan como primeros y como últimos en esta liga. */
    val topBottomCount: Int = 5,
    /** Marcador final; null mientras el partido no se jugó o no se registró. */
    val score: Score? = null,
    /** Foto de la tabla de cada equipo al publicar el partido; null si no se guardó. */
    val homeStats: TeamStats? = null,
    val awayStats: TeamStats? = null,
    val venue: String? = null
)

/** Números de un equipo en la tabla. [zone] es el texto de ESPN (p. ej. "Relegation"). */
data class TeamStats(
    val points: Int,
    val played: Int,
    val wins: Int,
    val draws: Int,
    val losses: Int,
    val goalsFor: Int,
    val goalsAgainst: Int,
    val zone: String? = null
) {
    val goalDifference: Int get() = goalsFor - goalsAgainst
}

data class Score(val home: Int, val away: Int)

data class League(
    val name: String = "",
    val key: String = "",
    val logoUrl: String? = null
)

data class TeamEntry(
    val name: String = "",
    val key: String = "",
    val pos: Int = 0,
    val logoUrl: String? = null
)
