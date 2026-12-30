package com.example.mzgsandroidhelper

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableIntStateOf
import com.mzgs.helper.AdmobConfig
import com.mzgs.helper.AdmobDebug
import com.mzgs.helper.AdmobMediation
import com.mzgs.helper.Ads
import com.mzgs.helper.ApplovinMaxConfig
import com.mzgs.helper.ApplovinMaxDebug
import com.mzgs.helper.ApplovinMaxMediation
import com.mzgs.helper.FirebaseAnalyticsManager
import com.mzgs.helper.MzgsHelper
import com.mzgs.helper.Pref
import com.mzgs.helper.Remote
import com.mzgs.helper.SimpleSplashHelper
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class App : Application() {

    private val activeExternalUiFlows = ConcurrentHashMap<Any, Activity>()
    private val skipNextBackgroundAppOpenLoad = AtomicBoolean(false)

    companion object {
        @Volatile
        private var instance: App? = null

        val remoteConfigVersion = mutableIntStateOf(0)

        /**
         * Guards external UI flows with a result callback (permission prompts, UMP, Settings)
         * so App Open ads are neither preloaded on background nor shown on return.
         */
        fun beginExternalUiFlow(activity: Activity): () -> Unit {
            val endAdSuppression = MzgsHelper.beginAppOpenAdSuppression(activity)
            val app = instance
            val token = Any()
            app?.activeExternalUiFlows?.put(token, activity)
            val ended = AtomicBoolean(false)
            return {
                if (ended.compareAndSet(false, true)) {
                    app?.activeExternalUiFlows?.remove(token)
                    endAdSuppression()
                }
            }
        }

        /**
         * Guards fire-and-forget external launches (share sheet, direct Settings intents)
         * so they don't trigger background App Open preloading.
         */
        fun suppressNextBackgroundAppOpenLoad() {
            instance?.skipNextBackgroundAppOpenLoad?.set(true)
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this

        FirebaseAnalyticsManager.initialize(this)
        FirebaseAnalyticsManager.logEvent("mzgs_app_started")
        Pref.init(this)

        val mainHandler = Handler(Looper.getMainLooper())
        Remote.addOnConfigAppliedListener {
            mainHandler.post { remoteConfigVersion.intValue += 1 }
        }
        Remote.init(this)

        AdmobMediation.config = AdmobConfig(
            INTERSTITIAL_AD_UNIT_ID = "",
            BANNER_AD_UNIT_ID = "",
            MREC_AD_UNIT_ID = "",
            APP_OPEN_AD_UNIT_ID = "",
            REWARDED_AD_UNIT_ID = "",
            NATIVE_AD_UNIT_ID = "",
            DEBUG = AdmobDebug(
                useTestAds = true,
            ),
        )

        ApplovinMaxMediation.config = ApplovinMaxConfig(
            INTERSTITIAL_AD_UNIT_ID = "b5d9132de55740f2",
            APP_OPEN_AD_UNIT_ID = "efacaf217df0d0c4",
            BANNER_AD_UNIT_ID = "2a850e4955fcac79",
            MREC_AD_UNIT_ID = "499681b3d7a48fbc",
            NATIVE_AD_UNIT_ID = "b93d53f11cb44097",
            REWARDED_AD_UNIT_ID = "",
            DEBUG = ApplovinMaxDebug(
                useEmptyIds = false,
            ),
        )

        MzgsHelper.registerFirstActivityCallbacks(
            application = this,
            onActivityResumed = { activity ->
                SimpleSplashHelper.showSplash(activity)

                val endUmpFlow = beginExternalUiFlow(activity)
                MzgsHelper.showUmpConsent(activity, forceShowDebug = true) {
                    endUmpFlow()
                    AdmobMediation.initialize(this@App) {
                        AdmobMediation.loadInterstitial(activity)
                    }
                    ApplovinMaxMediation.initialize(this@App) {
                        ApplovinMaxMediation.loadInterstitial(activity)
                    }

                    val splashDuration = if (MzgsHelper.isDebug(activity)) {
                        9_500
                    } else {
                        Remote.getLong("splash_time", 12_000)
                    }
                    SimpleSplashHelper.setDuration(splashDuration)
                    SimpleSplashHelper.startProgress(activity)
                }
            },
        )

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                skipNextBackgroundAppOpenLoad.set(false)
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) {
                activeExternalUiFlows.entries.removeIf { it.value === activity }
            }
        })

        MzgsHelper.registerAppLifecycleCallbacks(
            application = this,
            onGoBackground = { activity ->
                val skipOneShot = skipNextBackgroundAppOpenLoad.getAndSet(false)
                val shouldLoad = MzgsHelper.isAllowedCountry &&
                    !ApplovinMaxMediation.isFullscreenAdShowing &&
                    !skipOneShot &&
                    activeExternalUiFlows.isEmpty() &&
                    !hasExternalActivityOnTop(activity)
                if (shouldLoad) {
                    // Loads MAX first; falls back to direct AdMob only if MAX fails to load.
                    Ads.loadAppOpenAd(activity)
                }
            },
            onGoForeground = { activity ->
                if (MzgsHelper.isAllowedCountry && !ApplovinMaxMediation.isFullscreenAdShowing) {
                    Ads.showAppOpenAd(activity)
                }
            },
        )
    }

    @Suppress("DEPRECATION")
    private fun hasExternalActivityOnTop(activity: Activity): Boolean = try {
        val manager = activity.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        manager.appTasks.any { task ->
            val info = task.taskInfo
            info?.id == activity.taskId &&
                info.topActivity?.packageName?.let { it != activity.packageName } == true
        }
    } catch (_: RuntimeException) {
        false
    }
}
