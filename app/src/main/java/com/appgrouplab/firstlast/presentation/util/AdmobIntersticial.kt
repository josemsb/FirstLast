package com.appgrouplab.firstlast.presentation.util

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback

private const val AD_UNIT_ID = "ca-app-pub-3918734194731544/3959526616"

object AdMobManager {

    private var interstitialAd: InterstitialAd? = null
    private var isLoading = false

    // Pedido de mostrar que llegó antes de que el anuncio terminara de bajar
    private var waitingActivity: java.lang.ref.WeakReference<Activity>? = null
    private var waitingSince = 0L
    private const val WAIT_MS = 10_000L

    fun preload(context: Context) {
        if (interstitialAd != null || isLoading) return
        isLoading = true
        InterstitialAd.load(
            context,
            AD_UNIT_ID,
            AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    interstitialAd = ad
                    isLoading = false
                    Log.d("AdMob", "Intersticial listo")
                    // Si se pidió mostrarlo hace poco y la pantalla sigue activa, se muestra ahora
                    val waiting = waitingActivity?.get()
                    waitingActivity = null
                    if (waiting != null && !waiting.isFinishing &&
                        android.os.SystemClock.elapsedRealtime() - waitingSince < WAIT_MS &&
                        (waiting as? androidx.lifecycle.LifecycleOwner)?.lifecycle?.currentState
                            ?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) != false
                    ) {
                        showIfReady(waiting)
                    }
                }
                override fun onAdFailedToLoad(error: LoadAdError) {
                    interstitialAd = null
                    isLoading = false
                    waitingActivity = null
                    Log.e("AdMob", "Error al cargar: ${error.message}")
                }
            }
        )
    }

    fun showIfReady(activity: Activity, onDismiss: () -> Unit = {}) {
        val ad = interstitialAd
        if (ad == null) {
            Log.d("AdMob", "Anuncio no listo todavía")
            if (isLoading) {   // se muestra en cuanto termine de bajar, si es pronto
                waitingActivity = java.lang.ref.WeakReference(activity)
                waitingSince = android.os.SystemClock.elapsedRealtime()
            }
            onDismiss()
            return
        }
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                interstitialAd = null
                preload(activity)   // precarga el siguiente
                onDismiss()
            }
            override fun onAdFailedToShowFullScreenContent(error: com.google.android.gms.ads.AdError) {
                interstitialAd = null
                preload(activity)
                onDismiss()
            }
        }
        ad.show(activity)
    }
}
