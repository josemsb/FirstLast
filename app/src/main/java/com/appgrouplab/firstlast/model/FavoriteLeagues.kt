package com.appgrouplab.firstlast.model

/**
 * Ligas elegidas por el usuario ("Mis ligas"). `null` significa todas: así una liga
 * nueva entra sola para quien nunca filtró. Siempre queda al menos una marcada.
 */
object FavoriteLeagues {

    fun contains(favorites: Set<String>?, key: String): Boolean =
        favorites == null || key in favorites

    /** Marca o desmarca [key]. Devuelve `null` si quedaron todas marcadas. */
    fun toggle(favorites: Set<String>?, all: Set<String>, key: String, checked: Boolean): Set<String>? {
        val current = favorites ?: all
        val updated = if (checked) current + key else current - key
        return when {
            updated.isEmpty() -> favorites                // no se puede quedar sin ligas
            updated.containsAll(all) -> null
            else -> updated
        }
    }
}
