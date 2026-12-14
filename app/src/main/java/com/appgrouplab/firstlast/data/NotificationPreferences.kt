package com.appgrouplab.firstlast.data

import android.content.Context

class NotificationPreferences(context: Context) {

    private val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    var notificationsEnabled: Boolean
        get() = prefs.getBoolean(KEY_NOTIFICATIONS, true)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFICATIONS, value).apply()

    /** Ligas de "Mis ligas"; null = todas (ver model/FavoriteLeagues). */
    var favoriteLeagues: Set<String>?
        get() = prefs.getStringSet(KEY_FAVORITE_LEAGUES, null)?.toSet()
        set(value) = prefs.edit().apply {
            if (value == null) remove(KEY_FAVORITE_LEAGUES) else putStringSet(KEY_FAVORITE_LEAGUES, value)
        }.apply()

    companion object {
        private const val KEY_NOTIFICATIONS = "notifications_enabled"
        private const val KEY_FAVORITE_LEAGUES = "favorite_leagues"
    }
}
