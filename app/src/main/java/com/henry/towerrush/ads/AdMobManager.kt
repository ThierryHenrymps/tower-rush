package com.henry.towerrush.ads

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.henry.towerrush.BuildConfig

class AdMobManager(private val context: Context) {
    private var rewardedAd: RewardedAd? = null
    private var interstitialAd: InterstitialAd? = null
    private var isRewardedLoading = false
    private var isInterstitialLoading = false

    private val main = Handler(Looper.getMainLooper())
    private var interstitialPending = false

    /**
     * Partida em andamento? Carregar um anúncio ocupa o processador por alguns segundos, então o
     * intersticial espera a partida terminar. Pode ser chamado de qualquer thread, a cada quadro.
     */
    @Volatile var inMatch = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) main.post { if (interstitialPending) loadInterstitialAd() }
        }

    init {
        try {
            MobileAds.initialize(context) {
                loadRewardedAd()
                loadInterstitialAd()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun loadRewardedAd() {
        if (isRewardedLoading || rewardedAd != null) return
        isRewardedLoading = true
        val adUnitId = BuildConfig.REWARDED_AD_UNIT_ID
        val adRequest = AdRequest.Builder().build()
        RewardedAd.load(
            context,
            adUnitId,
            adRequest,
            object : RewardedAdLoadCallback() {
                override fun onAdLoaded(ad: RewardedAd) {
                    rewardedAd = ad
                    isRewardedLoading = false
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    rewardedAd = null
                    isRewardedLoading = false
                }
            }
        )
    }

    fun loadInterstitialAd() {
        if (isInterstitialLoading || interstitialAd != null) return
        interstitialPending = inMatch
        if (inMatch) return
        isInterstitialLoading = true
        val adUnitId = BuildConfig.INTERSTITIAL_AD_UNIT_ID
        val adRequest = AdRequest.Builder().build()
        InterstitialAd.load(
            context,
            adUnitId,
            adRequest,
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    interstitialAd = ad
                    isInterstitialLoading = false
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    interstitialAd = null
                    isInterstitialLoading = false
                }
            }
        )
    }

    fun isRewardedLoaded(): Boolean = rewardedAd != null
    fun isRewardedLoading(): Boolean = isRewardedLoading

    fun isInterstitialLoaded(): Boolean = interstitialAd != null

    fun showRewardedAd(activity: Activity, onRewarded: () -> Unit, onFailedOrClosed: () -> Unit) {
        val ad = rewardedAd
        if (ad != null) {
            ad.show(activity) { _ ->
                rewardedAd = null
                loadRewardedAd()
                onRewarded()
            }
        } else {
            onFailedOrClosed()
            loadRewardedAd()
        }
    }

    fun showInterstitialAd(activity: Activity, onAdClosed: () -> Unit) {
        val ad = interstitialAd
        if (ad != null) {
            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() {
                    interstitialAd = null
                    loadInterstitialAd()
                    onAdClosed()
                }

                override fun onAdFailedToShowFullScreenContent(adError: com.google.android.gms.ads.AdError) {
                    interstitialAd = null
                    loadInterstitialAd()
                    onAdClosed()
                }
            }
            ad.show(activity)
        } else {
            loadInterstitialAd()
            onAdClosed()
        }
    }
}
