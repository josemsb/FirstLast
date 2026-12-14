package com.appgrouplab.firstlast.model

/**
 * Traduce la zona de la tabla que trae ESPN ("Champions League", "Relegation"…) a lo
 * que se juega el equipo. Una zona desconocida devuelve null y la ficha no la muestra
 * (mejor nada que un texto en inglés o equivocado).
 */
object ZoneLabel {

    fun of(raw: String?): String? {
        val z = raw?.trim()?.lowercase() ?: return null
        return when {
            "relegation playoff" in z     -> "⚠️ Promoción por no descender"
            "relegated" in z               -> "⬇️ Descendido"
            "relegation" in z              -> "⬇️ Zona de descenso"
            "champions league qualifying" in z -> "🏆 Previa de Champions"
            "champions league" in z        -> "🏆 Zona de Champions"
            "europa league" in z           -> "🌍 Zona de Europa League"
            "conference league" in z       -> "🌍 Zona de Conference League"
            "libertadores" in z            -> "🏆 Zona de Libertadores"
            "sudamericana" in z            -> "🌎 Zona de Sudamericana"
            "playoff" in z || "liguilla" in z -> "✅ Zona de liguilla"
            "promotion" in z               -> "⬆️ Zona de ascenso"
            else                           -> null
        }
    }
}
