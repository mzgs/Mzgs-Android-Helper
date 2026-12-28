package com.mzgs.helper

import android.content.Context
import android.util.Log
import com.android.installreferrer.api.InstallReferrerClient
import com.android.installreferrer.api.InstallReferrerStateListener
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

data class UtmInfo(
    val source: String = "",
    val medium: String = "",
    val campaign: String = "",
    val term: String = "",
    val content: String = "",
    val rawReferrer: String = "",
)

internal fun parseUtmReferrer(rawReferrer: String): UtmInfo {
    val trimmed = rawReferrer.trim()
    if (trimmed.isEmpty()) return UtmInfo(rawReferrer = rawReferrer)

    var query = trimmed.trimStart('?')
    // Some campaign links double-encode the Play Store referrer parameter.
    if (!query.contains('=') && query.contains("%3d", ignoreCase = true)) {
        query = decodeQueryComponent(query).trimStart('?')
    }

    val params = mutableMapOf<String, String>()
    for (segment in query.split('&')) {
        if (segment.isEmpty()) continue
        val eq = segment.indexOf('=')
        if (eq <= 0) continue
        val key = decodeQueryComponent(segment.substring(0, eq)).trim().lowercase(Locale.ROOT)
        if (key.isEmpty()) continue
        val value = decodeQueryComponent(segment.substring(eq + 1))
        if (params[key].isNullOrEmpty()) {
            params[key] = value
        }
    }

    return UtmInfo(
        source = params["utm_source"].orEmpty(),
        medium = params["utm_medium"].orEmpty(),
        campaign = params["utm_campaign"].orEmpty(),
        term = params["utm_term"].orEmpty(),
        content = params["utm_content"].orEmpty(),
        rawReferrer = rawReferrer,
    )
}

private fun decodeQueryComponent(value: String): String = try {
    URLDecoder.decode(value, "UTF-8")
} catch (_: IllegalArgumentException) {
    value
}

internal class UtmReferrerFetcher(
    private val readCachedRaw: () -> String?,
    private val writeCachedRaw: (String) -> Unit,
) {
    private val lock = Any()
    private var inFlight = false
    private val pendingCallbacks = mutableListOf<(UtmInfo?) -> Unit>()

    fun getCached(): UtmInfo? = readCachedRaw()?.let(::parseUtmReferrer)

    fun fetch(
        onResult: (UtmInfo?) -> Unit = {},
        requestRawReferrer: ((String?) -> Unit) -> Unit,
    ) {
        var cachedResult: UtmInfo? = null
        var shouldStart = false
        synchronized(lock) {
            cachedResult = getCached()
            if (cachedResult == null) {
                pendingCallbacks.add(onResult)
                if (!inFlight) {
                    inFlight = true
                    shouldStart = true
                }
            }
        }

        if (cachedResult != null) {
            deliver(onResult, cachedResult)
            return
        }
        if (!shouldStart) return

        val finished = AtomicBoolean(false)
        val complete: (String?) -> Unit = { rawReferrer ->
            if (finished.compareAndSet(false, true)) {
                val result = rawReferrer?.let(::parseUtmReferrer)
                val callbacks = synchronized(lock) {
                    if (rawReferrer != null) {
                        try {
                            writeCachedRaw(rawReferrer)
                        } catch (e: Exception) {
                            logUtmError("Failed to cache Play Install Referrer", e)
                        }
                    }
                    inFlight = false
                    pendingCallbacks.toList().also { pendingCallbacks.clear() }
                }
                callbacks.forEach { deliver(it, result) }
            }
        }

        try {
            requestRawReferrer(complete)
        } catch (e: Exception) {
            logUtmError("Failed to start Play Install Referrer request", e)
            complete(null)
        }
    }

    private fun deliver(callback: (UtmInfo?) -> Unit, result: UtmInfo?) {
        try {
            callback(result)
        } catch (e: Exception) {
            logUtmError("UTM callback failed", e)
        }
    }
}

internal fun requestPlayInstallReferrer(
    context: Context,
    onComplete: (String?) -> Unit,
) {
    val client = InstallReferrerClient.newBuilder(context).build()
    val finished = AtomicBoolean(false)
    fun finish(rawReferrer: String?) {
        if (!finished.compareAndSet(false, true)) return
        runCatching { client.endConnection() }
        onComplete(rawReferrer)
    }

    try {
        client.startConnection(object : InstallReferrerStateListener {
            override fun onInstallReferrerSetupFinished(responseCode: Int) {
                if (responseCode == InstallReferrerClient.InstallReferrerResponse.OK) {
                    val raw = try {
                        client.installReferrer?.installReferrer.orEmpty()
                    } catch (e: Exception) {
                        logUtmError("Failed to read Play Install Referrer", e)
                        null
                    }
                    finish(raw)
                } else {
                    logUtmWarning("Play Install Referrer unavailable: responseCode=$responseCode")
                    finish(null)
                }
            }

            override fun onInstallReferrerServiceDisconnected() {
                finish(null)
            }
        })
    } catch (e: Exception) {
        logUtmError("Failed to connect Play Install Referrer", e)
        finish(null)
    }
}

private fun logUtmWarning(message: String) {
    try {
        Log.w("UtmHelper", message)
    } catch (_: RuntimeException) {
        // android.util.Log is unmocked in local JVM unit tests.
    }
}

private fun logUtmError(message: String, throwable: Throwable) {
    try {
        Log.e("UtmHelper", message, throwable)
    } catch (_: RuntimeException) {
        // android.util.Log is unmocked in local JVM unit tests.
    }
}
