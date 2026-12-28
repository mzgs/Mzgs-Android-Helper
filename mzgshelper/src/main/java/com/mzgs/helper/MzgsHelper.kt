package com.mzgs.helper

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telephony.TelephonyManager
import android.util.Log

import android.widget.Toast
import androidx.annotation.RequiresPermission
import androidx.annotation.MainThread
import com.google.android.ump.ConsentDebugSettings
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import org.json.JSONObject
import com.google.android.play.core.review.ReviewManagerFactory
import java.lang.ref.WeakReference
import java.net.URL
import java.util.*
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.CopyOnWriteArrayList

fun p(obj: Any) {
    Log.d("mzgslog", obj.toString())
    Log.d("mzgslog", "-------------------------------------------------------")
}

fun printLine(message: Any? = null) {
    val line = "-------------------------------------------------------"
    Log.d("mzgslog_line", line)
    message?.toString()?.takeIf { it.isNotEmpty() }?.let { Log.d("mzgslog_line", it) }
    Log.d("mzgslog_line", line)
}

object MzgsHelper {
    
    private const val TAG = "MzgsHelper"
    private const val UTM_REFERRER_PREF_KEY = "mzgs_install_referrer"
    private val firstActivityCreatedHandled = AtomicBoolean(false)
    private val firstActivityResumedHandled = AtomicBoolean(false)
    private var activityDetectRegistered = false
    private val onFirstActivityCreatedCallbacks = CopyOnWriteArrayList<(Activity) -> Unit>()
    private val onFirstActivityResumedCallbacks = CopyOnWriteArrayList<(Activity) -> Unit>()
    private var startedActivityCount = 0
    private var appWentToBackground = false
    private var foregroundNotificationPending = false
    private var appLifecycleActivityCallbacksRegistered = false
    private var appLifecycleComponentCallbacksRegistered = false
    private var onGoBackground: (Activity) -> Unit = {}
    private var onGoForeground: (Activity) -> Unit = {}
    private var lastStartedActivityRef: WeakReference<Activity>? = null
    private var lastResumedActivityRef: WeakReference<Activity>? = null
    private var pendingForegroundActivityRef: WeakReference<Activity>? = null
    private val appOpenSuppression = AppOpenAdSuppression()
    private val utmFetcher = UtmReferrerFetcher(
        readCachedRaw = {
            if (Pref.exists(UTM_REFERRER_PREF_KEY)) Pref.getString(UTM_REFERRER_PREF_KEY, "") else null
        },
        writeCachedRaw = { raw ->
            Pref.set(UTM_REFERRER_PREF_KEY, raw)
        },
    )
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    var onFirstActivityCreatedListener: ((Activity) -> Unit)? = null
    private val defaultRestrictedCountries: List<String> = listOf(
        "UK", "US", "GB", "CN", "MX", "JP", "KR", "AR", "HK", "IN",
        "PK", "TR", "VN", "RU", "SG", "MO", "TW", "PY"
    )
    private val allowedCountryRemoteListenerRegistered = AtomicBoolean(false)
    private val ipCountryFetchStarted = AtomicBoolean(false)
    @Volatile
    private var restrictedCountries: List<String> = defaultRestrictedCountries
    @Volatile
    private var fallbackRestrictedCountries: List<String> = defaultRestrictedCountries
    @Volatile
    private var allowedCountryContext: Context? = null

    @Volatile
    var isAllowedCountry = true
    @Volatile
    var IPCountry: String? = null

    private val activityDetectCallbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            if (firstActivityCreatedHandled.compareAndSet(false, true)) {
                onFirstActivityCreatedCallbacks.forEach { it(activity) }
                onFirstActivityCreatedListener?.invoke(activity)
            }
        }

        override fun onActivityStarted(activity: Activity) = Unit

        override fun onActivityResumed(activity: Activity) {
            markActivityResumed(activity)
            if (firstActivityResumedHandled.compareAndSet(false, true)) {
                onFirstActivityResumedCallbacks.forEach { it(activity) }
            }
        }

        override fun onActivityPaused(activity: Activity) {
            clearActivityResumed(activity)
        }

        override fun onActivityStopped(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) {
            appOpenSuppression.cancelFlows(activity)
        }
    }

    private val appLifecycleActivityCallbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityStarted(activity: Activity) {
            startedActivityCount += 1
            lastStartedActivityRef = WeakReference(activity)
            if (startedActivityCount == 1) {
                val shouldNotify = appWentToBackground
                if (appWentToBackground) {
                    appWentToBackground = false
                }
                if (shouldNotify) {
                    foregroundNotificationPending = true
                    pendingForegroundActivityRef = WeakReference(activity)
                }
            }
        }

        override fun onActivityResumed(activity: Activity) {
            markActivityResumed(activity)
            if (foregroundNotificationPending) {
                val pendingActivity = pendingForegroundActivityRef?.get()
                if (pendingActivity == null || pendingActivity === activity) {
                    foregroundNotificationPending = false
                    pendingForegroundActivityRef = null
                    onGoForeground(activity)
                }
            }
        }

        override fun onActivityPaused(activity: Activity) {
            clearActivityResumed(activity)
        }

        override fun onActivityStopped(activity: Activity) {
            if (hasExternalActivityOnTop(activity)) suppressAppOpenUntilResume(activity)
            if (startedActivityCount > 0) {
                startedActivityCount -= 1
            }
            val pendingActivity = pendingForegroundActivityRef?.get()
            if (pendingActivity === activity) {
                foregroundNotificationPending = false
                pendingForegroundActivityRef = null
            }
        }

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) {
            appOpenSuppression.cancelFlows(activity)
        }
    }

    private val appLifecycleComponentCallbacks = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && !appWentToBackground) {
                appWentToBackground = true
                lastStartedActivityRef?.get()?.let { onGoBackground(it) }
            }
        }

        override fun onConfigurationChanged(newConfig: Configuration) = Unit

        @Suppress("OVERRIDE_DEPRECATION")
        override fun onLowMemory() = Unit
    }

    fun registerFirstActivityCallbacks(
        application: Application,
        onActivityCreated: (Activity) -> Unit = {},
        onActivityResumed: (Activity) -> Unit = {},
    ) {
        onFirstActivityCreatedCallbacks += onActivityCreated
        onFirstActivityResumedCallbacks += onActivityResumed
        if (!activityDetectRegistered) {
            application.registerActivityLifecycleCallbacks(activityDetectCallbacks)
            activityDetectRegistered = true
        }
    }

    private fun markActivityResumed(activity: Activity) {
        lastResumedActivityRef = WeakReference(activity)
        clearAppOpenSuppressionAfterResume(activity)
    }

    internal val isAppOpenAdSuppressed: Boolean
        get() = appOpenSuppression.isSuppressed

    /**
     * Blocks app-open ads during a permission, authentication, billing, or other UI flow.
     * Call before launching; invoke the returned function on completion, cancellation, or
     * launch failure, on the main thread. Overlapping flows are independent. The return
     * through resume/foreground callbacks is also suppressed. Keep lifecycle callbacks registered.
     * Destroying the launching Activity releases its unfinished flows.
     */
    @MainThread
    fun beginAppOpenAdSuppression(activity: Activity): () -> Unit {
        val token = appOpenSuppression.beginFlow(activity)
        return {
            if (appOpenSuppression.endFlow(token, activity.taskId, activity.componentName.flattenToString())) {
                clearAppOpenSuppressionIfResumed(activity)
            }
        }
    }

    internal fun armAppOpenAdReturn(activity: Activity) {
        appOpenSuppression.armAdReturn(activity.taskId, activity.componentName.flattenToString())
    }

    internal fun cancelAppOpenAdReturn(activity: Activity) {
        appOpenSuppression.cancelAdReturn(activity.taskId, activity.componentName.flattenToString())
    }

    internal fun suppressAppOpenUntilResume(activity: Activity) {
        cancelAppOpenAdReturn(activity)
        appOpenSuppression.suppress(activity.taskId, activity.componentName.flattenToString())
        clearAppOpenSuppressionIfResumed(activity)
    }

    private fun clearAppOpenSuppressionIfResumed(activity: Activity) {
        // Some SDKs dismiss after the host has already resumed.
        if (lastResumedActivityRef?.get() === activity ||
            (!appLifecycleActivityCallbacksRegistered && !activityDetectRegistered)) {
            clearAppOpenSuppressionAfterResume(activity)
        }
    }

    private fun clearAppOpenSuppressionAfterResume(activity: Activity) {
        val generation = appOpenSuppression.resumed(activity.taskId, activity.componentName.flattenToString()) ?: return
        // Keep the guard through activity-result delivery and all foreground callbacks.
        mainHandler.post { appOpenSuppression.clear(generation) }
    }

    @Suppress("DEPRECATION")
    private fun hasExternalActivityOnTop(activity: Activity): Boolean = try {
        val manager = activity.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        // ponytail: detects external screens in our task; separate-task pickers need explicit integration.
        manager.appTasks.any { task ->
            val info = task.taskInfo
            info?.id == activity.taskId && info.topActivity?.packageName?.let { it != activity.packageName } == true
        }
    } catch (_: RuntimeException) {
        false // A removed task or unavailable task information must not break the host app.
    }

    private fun clearActivityResumed(activity: Activity) {
        if (lastResumedActivityRef?.get() === activity) {
            lastResumedActivityRef = null
        }
    }

    fun registerAppLifecycleCallbacks(
        application: Application,
        onGoBackground: (Activity) -> Unit = {},
        onGoForeground: (Activity) -> Unit = {},
    ) {
        this.onGoBackground = onGoBackground
        this.onGoForeground = onGoForeground
        if (!appLifecycleActivityCallbacksRegistered) {
            application.registerActivityLifecycleCallbacks(appLifecycleActivityCallbacks)
            appLifecycleActivityCallbacksRegistered = true
        }
        if (!appLifecycleComponentCallbacksRegistered) {
            application.registerComponentCallbacks(appLifecycleComponentCallbacks)
            appLifecycleComponentCallbacksRegistered = true
        }
    }

    fun isActivityForeground(activity: Activity): Boolean {
        if (activity.isFinishing || activity.isDestroyed) {
            return false
        }
        if (!appLifecycleActivityCallbacksRegistered) {
            return true
        }
        return startedActivityCount > 0 &&
            !appWentToBackground &&
            !foregroundNotificationPending &&
            lastResumedActivityRef?.get() === activity
    }


    
    fun showUmpConsent(
        activity: Activity,
        forceShowDebug: Boolean = false,
        onComplete: () -> Unit = {}
    ) {
        if (activity.isFinishing || activity.isDestroyed) {
            Log.w(TAG, "Activity is not in a valid state to show UMP consent form")
            onComplete()
            return
        }

        val context = activity.applicationContext
        val consentInformation = UserMessagingPlatform.getConsentInformation(context)
        val shouldForceShowDebug = forceShowDebug && isDebug(context)
        val requestParametersBuilder = ConsentRequestParameters.Builder()

        if (shouldForceShowDebug) {
            consentInformation.reset()
            requestParametersBuilder.setConsentDebugSettings(
                ConsentDebugSettings.Builder(context)
                    .setDebugGeography(ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_EEA)
                    .setForceTesting(true)
                    .build()
            )
        }

        consentInformation.requestConsentInfoUpdate(
            activity,
            requestParametersBuilder.build(),
            {
                Log.d(
                    TAG,
                    "UMP consent info updated: status=${consentInformation.consentStatus}, formAvailable=${consentInformation.isConsentFormAvailable}"
                )
                if (activity.isFinishing || activity.isDestroyed) {
                    Log.w(TAG, "Activity is not in a valid state to show consent form")
                    onComplete()
                    return@requestConsentInfoUpdate
                }
                val endSuppression = beginAppOpenAdSuppression(activity)
                try {
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                        endSuppression()
                        if (formError != null) {
                            Log.e(TAG, "UMP consent form error: ${formError.message}")
                        }
                        onComplete()
                    }
                } catch (e: RuntimeException) {
                    endSuppression()
                    throw e
                }
            },
            { requestError ->
                Log.e(TAG, "Failed to update UMP consent info: ${requestError.message}")
                onComplete()
            }
        )
    }

    
    
    fun isDebug(context: Context): Boolean {
        val flags = context.applicationInfo.flags
        val isDebuggable = (flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val isTestOnly = (flags and ApplicationInfo.FLAG_TEST_ONLY) != 0
        return isDebuggable || isTestOnly
    }
    
    fun showToast(context: Context, message: String, duration: Int = Toast.LENGTH_SHORT) {
        Toast.makeText(context.applicationContext, message, duration).show()
    }


    fun getPhoneCountries(context: Context): List<String> {
        val appContext = context.applicationContext
        var simCountry: String? = null
        var networkCountry: String? = null
        var localeCountry: String? = null
        try {
            val telephonyManager = appContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            telephonyManager?.let {
                simCountry = it.simCountryIso
                networkCountry = it.networkCountryIso
            }

            // Locale country reflects UI language region (e.g. en_US/en_GB), so only read it as a fallback.
            val locales = appContext.resources.configuration.locales
            if (!locales.isEmpty) {
                localeCountry = locales[0].country
            }
        } catch (e: Exception) {
            Log.e("LibHelper", "Error getting phone countries", e)
        }

        val countries = resolvePhoneCountries(simCountry, networkCountry, localeCountry)
        Log.d("LibHelper", "All detected countries: ${countries.joinToString(", ")}")
        return countries
    }

    /**
     * Set country using IP geolocation (async, non-blocking)
     */
    private fun maybeFetchIPCountry(context: Context) {
        val onlyFreeMusic = Remote.getBool("only_free_music", false)
        if (!shouldFetchIpCountry(onlyFreeMusic, isAllowedCountry, IPCountry)) {
            return
        }
        if (!ipCountryFetchStarted.compareAndSet(false, true)) {
            return
        }

        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val url = URL("https://ipinfo.io/json")
                val connection = url.openConnection()
                connection.connectTimeout = 5000
                connection.readTimeout = 9000

                val response = connection.getInputStream().bufferedReader().use { it.readText() }
                val json = JSONObject(response)
                val parsedCountry = json.optString("country").trim().uppercase(Locale.ROOT)
                IPCountry = parsedCountry.ifEmpty { "US" }
                Log.d("LibHelper", "IP country set to: $IPCountry")
                setIsAllowedCountry(appContext)
            } catch (e: Exception) {
                Log.e("LibHelper", "Error getting country from IP", e)
                IPCountry = "X"
            }
        }
    }

    fun initAllowedCountry(
        context: Context,
        debugAllow: Boolean? = null,
        defaultRestrictedCountries: List<String> = MzgsHelper.defaultRestrictedCountries,
    ) {
        if (debugAllow != null && isDebug(context)) {
            allowedCountryContext = null
            isAllowedCountry = debugAllow
            Log.d("LibHelper", "Debug mode with debugAllow=$debugAllow, setting isAllowedCountry to $debugAllow")
            return
        }
        val appContext = context.applicationContext
        fallbackRestrictedCountries = defaultRestrictedCountries.map { it.uppercase(Locale.ROOT) }
        restrictedCountries = fallbackRestrictedCountries
        allowedCountryContext = appContext
        if (allowedCountryRemoteListenerRegistered.compareAndSet(false, true)) {
            Remote.addOnConfigAppliedListener {
                allowedCountryContext?.let { countryContext ->
                    setRestrictedCountriesFromRemoteConfig()
                    setIsAllowedCountry(countryContext)
                    maybeFetchIPCountry(countryContext)
                }
            }
        }
        setRestrictedCountriesFromRemoteConfig()
        setIsAllowedCountry(appContext)
        maybeFetchIPCountry(appContext)
    }


    private fun setIsAllowedCountry(context: Context) {
        // Check if only free music mode is enabled
        if (Remote.getBool("only_free_music", false)) {
            val allowedCountries = Remote.getStringArray("allowed_countries", emptyList())
                .map { it.trim().uppercase(Locale.ROOT) }
            
            // Get all phone countries
            val phoneCountries = getPhoneCountries(context)
            
            // Check if any phone country is in the allowed list
            val isInAllowedCountry = phoneCountries.any { country ->
                allowedCountries.contains(country)
            } || (IPCountry?.let { allowedCountries.contains(it) } ?: false)
            
            isAllowedCountry = isInAllowedCountry
            Log.d("LibHelper", "Only free music mode enabled, isAllowedCountry: $isInAllowedCountry")
            return
        }
        
        // Get all phone countries
        val phoneCountries = getPhoneCountries(context)
        
        // Check if any phone country is in the restricted list
        val phoneCountryRestricted = phoneCountries.any { country ->
            restrictedCountries.contains(country)
        }
        
        // Check if IP country is in the restricted list
        val ipCountryRestricted = IPCountry?.let { country ->
            restrictedCountries.contains(country)
        } ?: false
        
        // Set isAllowedCountry to false if any country is restricted
        isAllowedCountry = !(phoneCountryRestricted || ipCountryRestricted)
        
        Log.d("LibHelper", "Phone countries: $phoneCountries")
        Log.d("LibHelper", "IP country: $IPCountry")
        Log.d("LibHelper", "Is allowed country: $isAllowedCountry")
    }

    /**
     * Set restricted countries from remote configuration , key : restricted_countries = ["US","FR"]
     */
  private fun setRestrictedCountriesFromRemoteConfig() {
        try {
            val remoteCountries = Remote.getStringArray("restricted_countries", fallbackRestrictedCountries)
            restrictedCountries = remoteCountries.map { it.uppercase(Locale.ROOT) }
            Log.d("LibHelper", "Restricted countries set from remote config: $restrictedCountries")
        } catch (e: Exception) {
            Log.e("LibHelper", "Error setting restricted countries from remote config, keeping default list", e)
        }
    }

    
    @RequiresPermission(Manifest.permission.ACCESS_NETWORK_STATE)
    fun isNetworkAvailable(context: Context): Boolean {
        val appContext = context.applicationContext
        return try {
            val hasPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                appContext.checkSelfPermission(Manifest.permission.ACCESS_NETWORK_STATE) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }

            if (!hasPermission) {
                Log.w(TAG, "ACCESS_NETWORK_STATE not granted, skipping check and assuming network available")
                return true
            }

            val connectivityManager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

            val network = connectivityManager.activeNetwork ?: return false
            val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false

            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (e: SecurityException) {
            Log.w(TAG, "ACCESS_NETWORK_STATE not available, assuming network available: ${e.message}")
            true
        }
    }

    
    fun getAppVersion(context: Context): String {
        val appContext = context.applicationContext
        return try {
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.packageManager.getPackageInfo(appContext.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            }
            packageInfo.versionName ?: "Unknown"
        } catch (e: PackageManager.NameNotFoundException) {

            "Unknown"
        }
    }
    
    fun getAppVersionCode(context: Context): Long {
        val appContext = context.applicationContext
        return try {
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.packageManager.getPackageInfo(appContext.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            }
            
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode.toLong()
            }
        } catch (e: PackageManager.NameNotFoundException) {

            -1L
        }
    }

    fun isSafe(context: Context): Boolean {
        return try {
            MzgsHelper.getAppVersion(context).toDouble() <= Remote.getDouble("safe", 0.9)
        } catch (e: Exception) {
            e.printStackTrace()
            true // Default to safe if there's an error
        }
    }
    
    /**
     * Returns the cached Play Store install referrer UTM data if previously fetched, or null.
     */
    fun getCachedUtm(context: Context): UtmInfo? {
        Pref.init(context.applicationContext)
        return utmFetcher.getCached()
    }

    /**
     * Reads Play Store install referrer UTM parameters once, caches them in [Pref], and passes
     * the parsed [UtmInfo] to [onResult] (or null if the Play Install Referrer request fails).
     * Subsequent calls return the cached value immediately without reconnecting to Play Store.
     */
    fun fetchUtm(
        context: Context,
        onResult: (UtmInfo?) -> Unit = {},
    ) {
        val appContext = context.applicationContext
        Pref.init(appContext)
        utmFetcher.fetch(onResult) { onComplete ->
            requestPlayInstallReferrer(appContext, onComplete)
        }
    }

    /**
     * Shows the native in-app rating dialog using Google Play In-App Review API
     * 
     * @param activity The activity from which to show the review dialog
     * @param rateName The name used for tracking rating events, defaults to "rate"
     * @param showAtCounts Optional array of counts at which to show the rating dialog
     */
    fun showInappRate(activity: android.app.Activity, rateName: String = "rate", showAtCounts: List<Int> = emptyList()) {
        if (showAtCounts.isNotEmpty()) {
            val ac = ActionCounter.increaseGet(rateName)
            if (!showAtCounts.contains(ac)) {
                return
            }
        }
        
        try {
            val manager = ReviewManagerFactory.create(activity)
            val request = manager.requestReviewFlow()
            
            request.addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val reviewInfo = task.result
                    
                    val endSuppression = beginAppOpenAdSuppression(activity)
                    try {
                        val flow = manager.launchReviewFlow(activity, reviewInfo)
                        flow.addOnCompleteListener { _ ->
                            endSuppression()
                            Log.d("LibHelper", "In-app review flow completed")
                        }
                    } catch (e: Exception) {
                        endSuppression()
                        Log.e("LibHelper", "Error showing in-app review dialog", e)
                    }
                } else {
                    Log.e("LibHelper", "Error requesting in-app review: ${task.exception}")
                }
            }
            
            ActionCounter.increase("${rateName}_inapp_rate_showed")
        } catch (e: Exception) {
            Log.e("LibHelper", "Error showing in-app review dialog", e)
        }
    }

}



/**
 * Remote Configuration Helper
 * Manages remote configuration settings fetched from a server
 */
object Remote {
    private const val REMOTE_CONFIG_INIT_TIMEOUT_MS = 30_000
    private const val REMOTE_CONFIG_INIT_SYNC_TIMEOUT_MS = 5_000
    private const val REMOTE_CONFIG_PREF_KEY = "mzgs_remote_config_json"
    private val remoteScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initLock = Any()
    @Volatile
    private var initDeferred: Deferred<Unit>? = null
    @Volatile
    private var initUrl: String? = null
    private val configAppliedListeners = CopyOnWriteArrayList<() -> Unit>()
    @Volatile
    private var app: JSONObject? = null
    private var applicationContext: Context? = null
    
    // Default restricted countries list


    /**
     * Initialize with application context and optionally fetch remote config
     * Call this method in your Application class onCreate or Activity onCreate
     *
     * @param context Context to use.
     * @param url Optional remote configuration URL (if provided, will fetch config asynchronously)
     */
    fun init(context: Context, url: String? = "https://raw.githubusercontent.com/mzgs/Android-Json-Data/refs/heads/master/android.json") {
        val appContext = context.applicationContext
        startRemoteConfigFetch(appContext, url, REMOTE_CONFIG_INIT_TIMEOUT_MS)
    }

    fun addOnConfigAppliedListener(listener: () -> Unit) {
        configAppliedListeners.add(listener)
    }

    /**
     * Starts remote config fetch and suspends until it finishes, fails, or the wait timeout elapses.
     * If the wait timeout elapses, the same fetch continues in the background.
     *
     * @param context Context to use.
     * @param timeoutMs Maximum time to wait before proceeding, in milliseconds.
     * @param url Optional remote configuration URL (if provided, will fetch config).
     * @param requestTimeoutMs Request connect/read timeout in milliseconds.
     */
    suspend fun initSync(
        context: Context,
        timeoutMs: Int = REMOTE_CONFIG_INIT_SYNC_TIMEOUT_MS,
        url: String? = "https://raw.githubusercontent.com/mzgs/Android-Json-Data/refs/heads/master/android.json",
        requestTimeoutMs: Int = REMOTE_CONFIG_INIT_TIMEOUT_MS
    ) {
        val appContext = context.applicationContext
        val fetch = startRemoteConfigFetch(appContext, url, requestTimeoutMs) ?: return
        withTimeoutOrNull(timeoutMs.toLong()) {
            fetch.await()
        }
    }

    private fun startRemoteConfigFetch(context: Context, url: String?, requestTimeoutMs: Int): Deferred<Unit>? {
        val appContext = context.applicationContext
        applicationContext = appContext
        Pref.init(appContext)
        loadCachedRemoteConfig()
        val configUrl = url?.takeIf { it.isNotEmpty() } ?: return null

        synchronized(initLock) {
            val existingFetch = initDeferred
            if (existingFetch != null && !existingFetch.isCompleted && initUrl == configUrl) {
                return existingFetch
            }

            initUrl = configUrl
            return remoteScope.async {
                if (MzgsHelper.isNetworkAvailable(appContext)) {
                    fetchRemoteConfig(configUrl, requestTimeoutMs)
                } else {
                    Log.w("Remote", "Network not available, using cached/default values")
                }
                Unit
            }.also {
                initDeferred = it
            }
        }
    }




    /**
     * Fetch remote configuration from URL
     * This is now a private method called internally by init
     */
    private suspend fun fetchRemoteConfig(url: String, timeoutMs: Int) {
        try {
            val response = withContext(Dispatchers.IO) {
                makeRequest(url, timeoutMs)
            }

            response?.let { data ->
                val jsonObj = jsonDecode(data)
                jsonObj?.let { json ->
                    val packageConfig = json.optJSONObject(getPackageName()) ?: JSONObject()
                    app = packageConfig
                    saveCachedRemoteConfig(packageConfig)
                    notifyConfigApplied()

                    if (packageConfig.length() == 0) {
                        Log.i("Remote", "No config found for package, using defaults")
                    } else {
                        Log.i("Remote", "Successfully fetched remote config")
                    }
                }
            } ?: run {
                Log.w("Remote", "Empty response from remote config, using defaults")
            }
        } catch (e: Exception) {
            Log.w("Remote", "Failed to fetch remote config, using cached/default values: ${e.message}")
            // Keep the already loaded cached config, or defaults when no cache exists.
        }
    }

    private fun loadCachedRemoteConfig() {
        val cachedJson = Pref.getString(REMOTE_CONFIG_PREF_KEY, "")
        app = if (cachedJson.isNotEmpty()) {
            jsonDecode(cachedJson) ?: JSONObject()
        } else {
            JSONObject()
        }
    }

    private fun saveCachedRemoteConfig(config: JSONObject) {
        Pref.set(REMOTE_CONFIG_PREF_KEY, config.toString())
    }

    private fun notifyConfigApplied() {
        configAppliedListeners.forEach { listener ->
            try {
                listener()
            } catch (e: Exception) {
                Log.e("Remote", "Remote config listener failed", e)
            }
        }
    }


    /**
     * Get boolean value from remote config
     */
    fun getBool(key: String, default: Boolean = false): Boolean {
        return if (app?.has(key) == true) app!!.optBoolean(key, default) else default
    }

    /**
     * Get integer value from remote config
     */
    fun getInt(key: String, default: Int = 0): Int {
        return if (app?.has(key) == true) app!!.optInt(key, default) else default
    }

    /**
     * Get string value from remote config
     */
    fun getString(key: String, default: String = ""): String {
        return if (app?.has(key) == true) app!!.optString(key, default) else default
    }

    /**
     * Get double value from remote config
     */
    fun getDouble(key: String, default: Double = 0.0): Double {
        return if (app?.has(key) == true) app!!.optDouble(key, default) else default
    }

    /**
     * Get long value from remote config
     */
    fun getLong(key: String, default: Long = 0L): Long {
        return if (app?.has(key) == true) app!!.optLong(key, default) else default
    }

    /**
     * Get string array from remote config
     */
    fun getStringArray(key: String, default: List<String> = listOf()): List<String> {
        if (app?.has(key) == true) {
            val jsonArray = app!!.optJSONArray(key)
            if (jsonArray != null) {
                val result = mutableListOf<String>()
                for (i in 0 until jsonArray.length()) {
                    jsonArray.optString(i)?.let { result.add(it) }
                }
                return result
            }
        }
        return default
    }

    /**
     * Get integer array from remote config
     */
    fun getIntArray(key: String, default: List<Int> = listOf()): List<Int> {
        if (app?.has(key) == true) {
            val jsonArray = app!!.optJSONArray(key)
            if (jsonArray != null) {
                val result = mutableListOf<Int>()
                for (i in 0 until jsonArray.length()) {
                    result.add(jsonArray.optInt(i))
                }
                return result
            }
        }
        return default
    }



    /**
     * Set a value in the remote config
     */
    fun setValue(key: String, value: Any) {
        try {
            app?.put(key, value)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }


    // Helper functions that would need to be implemented elsewhere or added here
    private suspend fun makeRequest(url: String, timeoutMs: Int): String? {
        return withContext(Dispatchers.IO) {
            try {
                val connection = URL(url).openConnection()
                connection.connectTimeout = timeoutMs
                connection.readTimeout = timeoutMs
                connection.connect()
                
                connection.getInputStream().bufferedReader().use { it.readText() }
            } catch (e: Exception) {
                Log.e("Remote", "Request failed: ${e.message}")
                null
            }
        }
    }

    private fun jsonDecode(data: String): JSONObject? {
        return try {
            JSONObject(data)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun getPackageName(): String {
        return applicationContext?.packageName ?: ""
    }



    /**
     * Gets the application context
     * @return The application context, or null if not initialized
     */
    fun getApplicationContext(): Context? {
        return applicationContext
    }
}




object Pref {
    private var applicationContext: Context? = null
    @Volatile
    private var sharedPreferences: android.content.SharedPreferences? = null

    fun init(context: Context) {
        applicationContext = context.applicationContext
        if (sharedPreferences == null) {
            sharedPreferences = applicationContext?.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
        }
    }

    private fun getSharedPreferences(): android.content.SharedPreferences? {
        val existing = sharedPreferences
        if (existing != null) {
            return existing
        }
        val context = applicationContext ?: return null
        return context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE).also {
            sharedPreferences = it
        }
    }

    fun <T> get(key: String, defaultValue: T): T {
        val prefs = getSharedPreferences() ?: return defaultValue

        @Suppress("UNCHECKED_CAST")
        return when (defaultValue) {
            is String -> prefs.getString(key, defaultValue) as T
            is Int -> prefs.getInt(key, defaultValue) as T
            is Boolean -> prefs.getBoolean(key, defaultValue) as T
            is Float -> prefs.getFloat(key, defaultValue) as T
            is Long -> prefs.getLong(key, defaultValue) as T
            is Double -> getDouble(key, defaultValue) as T
            else -> defaultValue
        }
    }

    fun <T> set(key: String, value: T?) {
        val prefs = getSharedPreferences() ?: return
        val editor = prefs.edit()

        when (value) {
            is String -> editor.putString(key, value)
            is Int -> editor.putInt(key, value)
            is Boolean -> editor.putBoolean(key, value)
            is Float -> editor.putFloat(key, value)
            is Long -> editor.putLong(key, value)
            is Double -> editor.putString(key, value.toString())
            else -> return
        }

        editor.apply()
    }

    fun remove(key: String) {
        getSharedPreferences()?.edit()?.remove(key)?.apply()
    }

    fun exists(key: String): Boolean {
        return getSharedPreferences()?.contains(key) ?: false
    }

    fun clearAll() {
        getSharedPreferences()?.edit()?.clear()?.apply()
    }

    fun getString(key: String, defaultValue: String): String {
        return getSharedPreferences()?.getString(key, defaultValue) ?: defaultValue
    }

    fun getBool(key: String, defaultValue: Boolean): Boolean {
        val prefs = getSharedPreferences() ?: return defaultValue
        return if (prefs.contains(key)) prefs.getBoolean(key, false) else defaultValue
    }

    fun getFloat(key: String, defaultValue: Float): Float {
        val prefs = getSharedPreferences() ?: return defaultValue
        return if (prefs.contains(key)) prefs.getFloat(key, 0f) else defaultValue
    }

    fun getInt(key: String, defaultValue: Int): Int {
        val prefs = getSharedPreferences() ?: return defaultValue
        return if (prefs.contains(key)) prefs.getInt(key, 0) else defaultValue
    }

    fun getDouble(key: String, defaultValue: Double): Double {
        val prefs = getSharedPreferences() ?: return defaultValue
        return if (prefs.contains(key)) {
            try {
                prefs.getString(key, null)?.toDouble() ?: defaultValue
            } catch (e: NumberFormatException) {
                defaultValue
            }
        } else {
            defaultValue
        }
    }
}

object ActionCounter {
    private val analyticData = mutableMapOf<String, Int>()

    fun initAnalyticData() {
        keys().forEach { analyticData[it] = get(it) }
    }

    fun increase(key: String, parameters: Map<String, Any> = emptyMap()) {
        val newValue = get(key) + 1
        Pref.set(key, newValue)
        analyticData[key] = newValue
        val keyList = keys().toMutableList()
        if (!keyList.contains(key)) {
            keyList.add(key)
            saveKeys(keyList)
        }
    }

    fun increaseGet(key: String): Int {
        increase(key)
        return get(key)
    }

    fun keys(): List<String> {
        val keyListJson = Pref.getString("keyList", "")
        if (keyListJson.isEmpty()) return emptyList()

        return try {
            val jsonArray = JSONObject("{\"keys\":$keyListJson}").getJSONArray("keys")
            val result = mutableListOf<String>()
            for (i in 0 until jsonArray.length()) {
                result.add(jsonArray.getString(i))
            }
            result
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    fun saveKeys(keyList: List<String>) {
        try {
            val jsonArray = org.json.JSONArray()
            keyList.forEach { jsonArray.put(it) }
            Pref.set("keyList", jsonArray.toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun get(key: String): Int {
        return Pref.getInt(key, 0)
    }
}

internal fun resolvePhoneCountries(
    simCountry: String?,
    networkCountry: String?,
    localeCountry: String?,
): List<String> {
    val countries = mutableListOf<String>()
    fun addNormalized(code: String?) {
        val normalized = code?.trim()?.uppercase(Locale.ROOT).orEmpty()
        if (normalized.isNotEmpty() && normalized !in countries) {
            countries.add(normalized)
        }
    }

    addNormalized(simCountry)
    addNormalized(networkCountry)
    if (countries.isEmpty()) {
        addNormalized(localeCountry)
    }
    return countries
}

internal fun shouldFetchIpCountry(
    onlyFreeMusic: Boolean,
    isAllowedCountry: Boolean,
    ipCountry: String?,
): Boolean = ipCountry == null && (onlyFreeMusic || isAllowedCountry)
