package com.appgrouplab.firstlast.model

import kotlin.math.ceil

/**
 * Regla de la app: un equipo de los primeros de la tabla contra uno de los últimos.
 *
 * Cuántos equipos cuentan como "primeros" y "últimos" es el 25 % de la liga,
 * redondeado hacia arriba (16 equipos → 4, 18 o 20 → 5, 30 → 8).
 * Una liga puede fijar otro número con el campo `topBottomCount` en Firestore.
 *
 * El agente (scripts/actualizar_partidos.py → top_bottom_count) usa la misma fórmula.
 */
object TopBottomRule {

    const val SHARE = 0.25

    fun count(leagueSize: Int, override: Int? = null): Int =
        override?.takeIf { it > 0 } ?: ceil(leagueSize * SHARE).toInt()

    fun matches(homePos: Int, awayPos: Int, leagueSize: Int, count: Int): Boolean {
        if (count < 1 || 2 * count > leagueSize) return false   // los grupos se solaparían
        val bottomStart = leagueSize - count + 1
        val homeTop = homePos in 1..count
        val awayTop = awayPos in 1..count
        val homeBottom = homePos in bottomStart..leagueSize
        val awayBottom = awayPos in bottomStart..leagueSize
        return (homeTop && awayBottom) || (awayTop && homeBottom)
    }
}
