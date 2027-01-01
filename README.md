# Mzgs-Android-Helper
[![JitPack](https://jitpack.io/v/mzgs/Mzgs-Android-Helper.svg)](https://jitpack.io/#mzgs/Mzgs-Android-Helper)  

Android helper library with utility tools and dual ad mediation (AdMob + AppLovin MAX).

## 🚀 Features
- Dual-network ads helper with ordered fallback (AdMob + AppLovin MAX).
- Fullscreen ad helpers: interstitial, rewarded, and app open with callbacks.
- Compose ad views for banner, MREC, and native ads (AdMob + AppLovin).
- UMP consent flow helper with optional debug EEA forcing.
- Simple splash screen with progress + auto-dismiss.
- Remote config (JSON), country allow/deny gating, Play Install Referrer UTM helper, and in-app review helper.
- Firebase Analytics helper for ad events plus simple prefs/counters.

## ✅ Requirements

- minSdk 24, compileSdk 37 or higher
- Java 17 / Kotlin JVM target 17
- Jetpack Compose enabled for banner/MREC/native composables
- Aligned BOM / Coroutines versions (same or newer than `mzgshelper/build.gradle.kts` — see [BOM & Dependency Alignment](#bom--dependency-alignment))


## 📦 Installation

> No version catalogs are used; all dependency versions live in the Gradle files. The library builds with `compileSdk 37` and `minSdk 24`; consuming apps must also use `compileSdk 37` or higher.

Building this repository requires Gradle 9.3.1 (provided by `./gradlew`), Android
Gradle Plugin 9.1.1, JDK 17 or 21, and Android SDK 37. Set Android Studio's Gradle
JDK or `JAVA_HOME` to that JDK; the bundled Javadoc generator fails on JDK 25.
AGP supplies built-in Kotlin; the Kotlin compiler and Compose compiler plugin
use 2.4.21.

```sh
./gradlew :mzgshelper:build :mzgshelper:publishToMavenLocal :app:assembleDebug
```

### Using JitPack

Add the required repositories to your `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
```

Then add the dependency to your app's `build.gradle.kts`:

```kotlin
dependencies {
    implementation("com.github.mzgs:Mzgs-Android-Helper:<version>")
}
```
 

## 🔧 Build Configuration

### BOM & Dependency Alignment

`mzgshelper/build.gradle.kts` declares Compose BOM, Firebase BOM, and Coroutines
with `implementation(...)`, which Maven/Gradle publishes onto a consuming app's
**runtime** classpath only—not its **compile** classpath.

If a consuming app declares an **older** version of these dependencies, Kotlin
compiles against the app's older version while the APK packages the newer
version pulled in by `Mzgs-Android-Helper`. This compile/runtime skew can cause
production crashes such as `java.lang.NoSuchMethodError` in Jetpack Compose /
Material 3 (for example, `Slider` or other composables whose Kotlin default-arg
signatures change between minor versions).

Keep your app's `libs.versions.toml` / `build.gradle.kts` at **the same or newer**
versions as `mzgshelper/build.gradle.kts`:

| Dependency | Minimum Version in `mzgshelper` |
|---|---|
| `androidx.compose:compose-bom` | `2026.12.00` |
| `com.google.firebase:firebase-bom` | `35.3.0` |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | `1.11.0` |

> **Maintainer note:** Whenever you bump `compose-bom`, `firebase-bom`, or
> `kotlinx-coroutines-android` in `mzgshelper/build.gradle.kts`, update the
> table above in the same commit and align consuming apps when upgrading their
> `Mzgs-Android-Helper` version.

To verify there is no compile-vs-runtime version mismatch before shipping a release:

```sh
./gradlew :app:dependencies --configuration releaseCompileClasspath | grep -E "compose-bom|material3:|firebase-bom|kotlinx-coroutines-android"
./gradlew :app:dependencies --configuration releaseRuntimeClasspath | grep -E "compose-bom|material3:|firebase-bom|kotlinx-coroutines-android"
```

### R8 / ProGuard

The library is published without minification so the consuming application can
optimize it together with the rest of its code. Enable `isMinifyEnabled = true`
and `isShrinkResources = true` in the application's release build and use
`proguard-android-optimize.txt`.

The helper's `consumer-rules.pro` intentionally adds no keep rules: helper code
uses direct API calls, and ad SDKs/adapters supply their own consumer rules.
Do not copy package-wide keep rules for `com.mzgs.helper`, Google Ads, or other
SDKs into the application. Add only narrowly scoped rules when introducing a
specific reflection or serialization requirement.

These consumer-rule changes only reach JitPack consumers after publishing a new
tag/commit and updating their dependency version. Existing `5.1` artifacts keep
their old rules. Verify a minified consuming app and exercise consent, ad
initialization, fullscreen ads, and Compose ad views before release.

### Android Manifest & Permissions

Add to your `AndroidManifest.xml`:

```xml
<uses-permission android:name="android.permission.INTERNET" />
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
<uses-permission android:name="android.permission.ACCESS_WIFI_STATE" />
<uses-permission android:name="com.google.android.gms.permission.AD_ID" />

<application>
    <!-- Optional: delay app measurement until consent/setup is complete. -->
    <meta-data
        android:name="com.google.android.gms.ads.DELAY_APP_MEASUREMENT_INIT"
        android:value="true" />

    <!-- AdMob App ID (Required if using AdMob) -->
    <meta-data
        android:name="com.google.android.gms.ads.APPLICATION_ID"
        android:value="ca-app-pub-XXXXXXXXXXXXXXXX~YYYYYYYYYY" />
    
    <!-- AppLovin SDK Key (Required if using AppLovin) -->
    <meta-data
        android:name="applovin.sdk.key"
        android:value="YOUR_SDK_KEY_HERE" />
</application>
```

## 🧩 Example Usage

### Application class (App.kt)

```kotlin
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
            DEBUG = AdmobDebug(useTestAds = true),
        )

        ApplovinMaxMediation.config = ApplovinMaxConfig(
            INTERSTITIAL_AD_UNIT_ID = "YOUR_MAX_INTERSTITIAL_AD_UNIT_ID",
            APP_OPEN_AD_UNIT_ID = "YOUR_MAX_APP_OPEN_AD_UNIT_ID",
            BANNER_AD_UNIT_ID = "YOUR_MAX_BANNER_AD_UNIT_ID",
            MREC_AD_UNIT_ID = "YOUR_MAX_MREC_AD_UNIT_ID",
            NATIVE_AD_UNIT_ID = "YOUR_MAX_NATIVE_AD_UNIT_ID",
            REWARDED_AD_UNIT_ID = "",
            DEBUG = ApplovinMaxDebug(useEmptyIds = false),
        )

        MzgsHelper.registerFirstActivityCallbacks(
            application = this,
            onActivityResumed = { activity ->
                // SimpleSplashHelper.setCustomImage(R.drawable.splash)
                SimpleSplashHelper.showSplash(activity)

                val endUmpFlow = beginExternalUiFlow(activity)
                MzgsHelper.showUmpConsent(activity, forceShowDebug = false) {
                    endUmpFlow()
                    // Preload interstitials at startup; load App Open only when the user backgrounds the app.
                    AdmobMediation.initialize(this@App) {
                        AdmobMediation.loadInterstitial(activity)
                    }
                    ApplovinMaxMediation.initialize(this@App) {
                        ApplovinMaxMediation.loadInterstitial(activity)
                    }

                    val splashDuration = if (MzgsHelper.isDebug(activity)) {
                        500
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
```

> **Important:** Do **not** add an `else { AdmobMediation.showAppOpenAd(activity) }` branch inside `onGoForeground` when `ApplovinMaxMediation.isFullscreenAdShowing` is `true`—that would attempt to show an AdMob App Open ad on top of an active MAX fullscreen ad. Also avoid eagerly preloading App Open ads on cold start; call `Ads.loadAppOpenAd(activity)` inside `onGoBackground` (which loads networks in waterfall order—loading `admob` only if `applovin` fails to load—and does not auto-reload or loop retries in the foreground) to keep AdMob Show Rate healthy.

App-open ads are automatically suppressed when returning from an external activity
in the app's task (including the standard document/media picker), and after an
AdMob or AppLovin interstitial/rewarded ad closes. Suppression lasts through the
host's resume and foreground callbacks; subsequent normal background/foreground
transitions can show ads again. Both `Ads` and direct mediation app-open APIs honor
this guard. Keep the existing lifecycle registration; no picker-call changes are
needed for same-task pickers. Separate-task pickers cannot be detected this way.
Failed ad displays still allow the existing app-open fallback.

UMP consent (`showUmpConsent`) and in-app review (`showInappRate`) also suppress
app-open ad **display** automatically while their UI is active and through the return.
When loading App Open ads in `onGoBackground`, wrap permission requests, Settings
launches, sign-in, billing, biometric authentication, or update flows with
`App.beginExternalUiFlow(activity)` (which wraps `MzgsHelper.beginAppOpenAdSuppression(activity)`)
and invoke its returned function from the completion/cancellation callback, including
failures. For fire-and-forget launches like `Intent.createChooser(...)`, call
`App.suppressNextBackgroundAppOpenLoad()` right before `startActivity(...)`.
Both calls must run on the main thread. For example, inside your Activity:

```kotlin
private var endPermissionFlow: (() -> Unit)? = null
private val permissionLauncher = registerForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions()
) { result ->
    endPermissionFlow?.invoke()
    endPermissionFlow = null
    // Handle granted/denied permissions here.
}

fun requestAppPermissions(permissions: Array<String>) {
    if (endPermissionFlow != null) return
    endPermissionFlow = App.beginExternalUiFlow(this)
    try {
        permissionLauncher.launch(permissions)
    } catch (e: RuntimeException) {
        endPermissionFlow?.invoke()
        endPermissionFlow = null
        throw e
    }
}
```

Import `androidx.activity.result.contract.ActivityResultContracts`. These explicit
flows can overlap safely; completing one does not unblock another. Permission
dialogs are not detected automatically, so wrap the actual request in the host
app. Destroying the launching Activity releases its unfinished flows. Existing
file-picker integration needs no changes.

### Init listeners

```kotlin
// Runs after both AdMob and AppLovin MAX initialization callbacks complete.
// If both are already initialized, it runs immediately.
Ads.setInitListener {
    // Both SDKs are ready. Preload only the formats you actually expect to show soon.
    ApplovinMaxMediation.loadInterstitial(activity)
}

// Runs after AppLovin MAX initialization completes.
// If AppLovin MAX is already initialized, it runs immediately.
ApplovinMaxMediation.setInitListener {
    // AppLovin MAX is ready.
}
```

### Ad revenue listener

Register a single listener to receive positive impression-level earnings (`revenue > 0.0`) from
both AdMob and AppLovin MAX across all ad formats (interstitial, rewarded, app open, banner, MREC,
native):

```kotlin
Ads.setAdRevenueListener { earning ->
    // Send earning.revenue, earning.currency, earning.network, earning.adSource,
    // earning.adType, earning.adUnitId, earning.precision to your server.
}

// Pass null to remove the listener.
Ads.setAdRevenueListener(null)
```

For AdMob, enable **Impression-level ad revenue** in the AdMob console (**Settings -> Account -> Account controls**); otherwise AdMob reports `0.0` and the listener will not be invoked.

### MainActivity splash completion

Optional custom splash image:

```kotlin
// Call before SimpleSplashHelper.showSplash(activity) in App.kt.
SimpleSplashHelper.setCustomImage(R.drawable.my_splash_image)
```

Without `setCustomImage`, the splash keeps the default rotating app logo behavior.
In the example app, the splash is shown and started from `App.kt`; `MainActivity`
only sets the completion callback and unlocks the main content after splash ads.

```kotlin
override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()

    lifecycleScope.launch {
        val activity = this@MainActivity

        MzgsHelper.initAllowedCountry(
            context = activity,
            debugAllow = true,
            defaultRestrictedCountries = listOf(
                "UK", "US", "GB", "CN", "MX", "JP", "KR", "AR", "HK",
                "IN", "PK", "TR", "VN", "RU", "SG", "MO", "TW", "PY", "BR",
            ),
        )

        SimpleSplashHelper.setOnComplete {
            FirebaseAnalyticsManager.logEvent("mzgs_splash_completed")

            if (!MzgsHelper.isAllowedCountry) {
                isSplashComplete.value = true
                return@setOnComplete
            }

            Ads.showSplashAds(activity) {
                FirebaseAnalyticsManager.logEvent("mzgs_splash_completed_ads_closed")
                isSplashComplete.value = true
            }
        }
    }

    setContent {
        MzgsAndroidHelperTheme {
            val remoteConfigVersion = App.remoteConfigVersion.intValue
            MainExampleScreen(
                isSplashComplete = isSplashComplete.value,
                remoteConfigVersion = remoteConfigVersion,
            )
        }
    }
}
```

### Fullscreen ads with fallback ordering

```kotlin
// Preload interstitials after SDK init completes.
// If a network has no cached ad when showInterstitial/showRewarded is called,
// it automatically triggers a bounded background load for subsequent calls.
ApplovinMaxMediation.loadInterstitial(activity)

Ads.showInterstitial(
    activity,
    networks = "applovin,admob",
) { adShowed ->
    // adShowed is true only when an ad was actually shown and then closed.
}

Ads.loadRewarded(activity, networks = "admob,applovin")

Ads.showRewarded(
    activity,
    networks = "admob,applovin",
    onRewarded = { type, amount ->
        // Reward the user.
    },
) { adShowed ->
    // adShowed is true only when a rewarded ad was actually shown and then closed.
}
```

`showInterstitial`, `showRewarded`, and `showAppOpenAd` report the final show result through
`onAdClosed(adShowed)`.
If a cached interstitial, rewarded, or app open ad is selected but fails while showing, the helper
tries the next configured network before calling `onAdClosed`.
If a network has no cached ad (and no retry is already scheduled), `showInterstitial` and
`showRewarded` automatically trigger a bounded background load (up to 4 backoff retries) so a
subsequent attempt can serve it.

### Interstitial with cycle (remote-configurable)

```kotlin
Ads.showInterstitialWithCycle(
    activity = activity,
    name = "interstitial_cycle_home",
    defaultValue = 3,
    startAfter = 1,
    networks = "applovin,admob",
    onAdShowFailed = { network, errorMessage ->
        // Called if a loaded ad fails while showing.
    },
) { adShowed ->
    // adShowed is true only when an ad was actually shown and then closed.
}
```

`startAfter` defaults to `0` and is the fallback for the Remote Config key
`<name>_start_after`. It skips that many calls before cycle counting starts. For example, when
`name = "interstitial_cycle_home"`, set `interstitial_cycle_home_start_after` to `1`; with a cycle
value of `2`, the interstitial is shown on calls 3, 5, 7, and so on.

#### Activity navigation & back-press safety

Always perform `startActivity(...)` or `finish()` **inside `onAdClosed`**—never call `finish()`
immediately after `showInterstitialWithCycle(...)`, and never call `showInterstitial*` inside an
Activity's `onCreate()` before it is `RESUMED`:

```kotlin
// Opening a new Activity:
Ads.showInterstitialWithCycle(
    activity = this,
    name = "interstitial_on_player_open",
    defaultValue = 3,
) {
    startActivity(intent)
}

// Closing on back press (with double-tap guard):
onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
    override fun handleOnBackPressed() {
        isEnabled = false
        Ads.showInterstitialWithCycle(
            activity = this@PlayerActivity,
            name = "interstitial_on_play_back",
            defaultValue = 2,
        ) {
            if (!isFinishing && !isDestroyed) {
                finish()
            }
        }
    }
})
```

### Compose banners, MREC, and native ads

The example screen keeps the network order editable and passes the same value
to fullscreen and Compose ad helpers. If all configured networks fail initial load,
`Ads.showBanner` and `Ads.showMrec` automatically retry with bounded exponential backoff
(`30s -> 60s -> 120s`, up to 3 retry rounds) while the composable stays attached.

```kotlin
var networks by remember { mutableStateOf("applovin,admob") }
var appliedNetworks by remember { mutableStateOf(networks) }
var showBanner by remember { mutableStateOf(false) }
var showMrec by remember { mutableStateOf(false) }
var showNative by remember { mutableStateOf(false) }

OutlinedTextField(
    value = networks,
    onValueChange = { networks = it },
    label = { Text("Networks order") },
    supportingText = { Text("Comma separated: applovin,admob") },
)

Button(
    onClick = {
        Ads.showInterstitial(activity, networks = networks) {
            onEventUpdate("Interstitial closed")
        }
    },
) {
    Text("Show interstitial")
}

Button(
    onClick = {
        appliedNetworks = networks
        showBanner = true
    },
) {
    Text("Show banner")
}

Button(
    onClick = {
        appliedNetworks = networks
        showMrec = true
    },
) {
    Text("Show MREC")
}

Button(
    onClick = {
        appliedNetworks = networks
        showNative = true
    },
) {
    Text("Show native")
}

if (showBanner) {
    Ads.showBanner(
        modifier = Modifier.fillMaxWidth(),
        networks = appliedNetworks,
        adSize = AdSize.BANNER,
    ) { errorMessage ->
        onEventUpdate("Banner failed: $errorMessage")
    }
}

if (showMrec) {
    Ads.showMrec(
        modifier = Modifier.fillMaxWidth(),
        networks = appliedNetworks,
    ) { errorMessage ->
        onEventUpdate("MREC failed: $errorMessage")
    }
}

if (showNative) {
    Ads.showNativeAd(
        modifier = Modifier
            .fillMaxWidth()
            .height(300.dp),
        networks = appliedNetworks,
    ) { errorMessage ->
        onEventUpdate("Native failed: $errorMessage")
    }
}
```

### Remote config + country gating

```kotlin
Remote.init(application)
MzgsHelper.initAllowedCountry(
    activity,
    defaultRestrictedCountries = listOf("US", "GB", "CN"),
)
if (!MzgsHelper.isAllowedCountry) {
    // Skip monetization or limit features.
}

// Remote.init loads the last fetched config from prefs immediately,
// then fetches in the background with a 30-second timeout.
// New remote values are applied and saved to prefs when the fetch completes.
val splashTime = Remote.getLong("splash_time", 11_000)
```

Country detection checks telephony SIM (`simCountryIso`) and network (`networkCountryIso`)
codes first, and only falls back to device locale (`locales[0].country`) when both are empty
(so English-language devices with a local SIM are not misclassified as `US`/`GB`). In whitelist
mode (`only_free_music = true`), IP country lookup still runs and re-evaluates `isAllowedCountry`
automatically once remote config is applied.

To react to newly fetched remote config in Compose **without** blocking startup, register
`Remote.addOnConfigAppliedListener` before calling `Remote.init(application)` (as shown in
`App.kt` above) and observe the version state (`App.remoteConfigVersion.intValue`) in your UI.

If you need remote values before continuing, use `initSync` from a coroutine.
It reads cached values first, then waits for the fetch to finish or fail, and defaults to waiting 5 seconds.
If the wait timeout elapses, the same fetch continues in the background and remote values are applied when it completes.

```kotlin
lifecycleScope.launch {
    Remote.initSync(application, timeoutMs = 5_000)

    val splashTime = Remote.getLong("splash_time", 11_000)
}
```

Custom URL with a custom wait timeout:

```kotlin
Remote.initSync(
    context = application,
    timeoutMs = 10_000,
    url = "https://example.com/android.json",
)
```

### Install UTM attribution

Read Play Store install referrer UTM parameters (`utm_source`, `utm_medium`, `utm_campaign`,
`utm_term`, `utm_content`, plus `rawReferrer`) once and cache them in `Pref`:

```kotlin
// Call on startup (e.g. in App.onCreate or MainActivity.onCreate).
// Subsequent calls return the cached value immediately without reconnecting to Play Store.
MzgsHelper.fetchUtm(this) { utm ->
    if (utm != null) {
        // Use utm.source, utm.medium, utm.campaign, utm.term, utm.content, utm.rawReferrer.
    }
}

// Synchronous read of the cached UTM data (returns null until fetchUtm succeeds).
val cachedUtm = MzgsHelper.getCachedUtm(this)
```

Failed Play Install Referrer lookups (for example, when Play Store is unavailable) return `null`
and are not cached, so a later launch can retry.

### Other helpers

- `SimpleSplashHelper` for quick splash UI with progress.
- `MzgsHelper.showInappRate(...)` for Google Play in-app review prompts.
- `Pref` + `ActionCounter` for lightweight local storage and counters.

```kotlin
// In-app review prompt (optionally show at specific counts)
MzgsHelper.showInappRate(
    activity = activity,
    rateName = "rate",
    showAtCounts = listOf(3, 7, 12),
)
```

```kotlin
// Pref + ActionCounter
Pref.init(application)

val launchCount = ActionCounter.increaseGet("app_launch")
if (launchCount % 5 == 0) {
    // Do something every 5 launches.
}

Pref.set("user_name", "Mustafa")
val userName = Pref.get("user_name", "Guest")

// Remove or reset
Pref.remove("user_name")
Pref.clearAll()
```

```kotlin
// Remote config quick example
Remote.init(application)
val splashTime = Remote.getLong("splash_time", 11_000)
val isFeatureEnabled = Remote.getBool("new_feature", false)
```

## Mediation adapters
- AdMob Mediation adapters

 ```kotlin
    implementation("com.google.ads.mediation:applovin:13.5.1.0")
    implementation("com.google.ads.mediation:fyber:8.4.2.0")
    implementation("com.google.ads.mediation:vungle:7.6.2.0")
    implementation("com.unity3d.ads:unity-ads:4.16.5")
    implementation("com.google.ads.mediation:unity:4.16.5.0")
 ```

- AppLovin MAX Mediation adapters

 ```kotlin
    implementation("com.applovin.mediation:google-adapter:25.4.0.0")
    implementation("com.applovin.mediation:unityads-adapter:4.20.0.0")
    implementation("com.applovin.mediation:fyber-adapter:8.4.7.0")
    implementation("com.applovin.mediation:vungle-adapter:7.7.8.0")
    implementation("com.applovin.mediation:chartboost-adapter:9.14.0.0")
    implementation ("com.applovin.mediation:bytedance-adapter:8.3.0.3.0")
 ```

### Pangle resource shrinking

MzgsHelper includes Pangle resource keep rules in
`mzgshelper/src/main/res/raw/com_mzgs_helper_pangle_keep.xml`. These rules ship in
the library AAR and apply to the consuming app's resource shrinker, so apps using
this version do not need to create their own `res/raw/pangle_keep.xml`.

Pangle resolves some resources by name. The rules preserve matching resources
when the ByteDance/Pangle adapter is present, preventing release resource
shrinking from removing them and causing `TTLandingPageActivity` to crash with
`String resource ID #0x0`. The adapter dependency must still be added by the app.
