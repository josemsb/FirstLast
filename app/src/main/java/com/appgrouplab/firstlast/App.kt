package com.appgrouplab.firstlast

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.appgrouplab.firstlast.data.MatchNotificationWorker
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.google.android.gms.ads.MobileAds

class App : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        MobileAds.initialize(this) {}
        createNotificationChannel()
    }

    /**
     * Cargador de imágenes (escudos y logos) con la descarga por red registrada a mano.
     * Coil la encuentra sola con ServiceLoader, pero R8 puede quitar ese registro en la
     * versión release y los logos dejarían de cargarse.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory()) }
            .build()

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            MatchNotificationWorker.CHANNEL_ID,
            "Partidos próximos",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Aviso 1 hora antes de cada partido"
        }
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(channel)
    }
}
