package com.mzgs.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppOpenWaterfallTest {

    @Test
    fun fullscreenRetryDelayIsBoundedToFourAttempts() {
        assertNull(fullscreenRetryDelayMs(-1))
        assertEquals(8_000L, fullscreenRetryDelayMs(0))
        assertEquals(16_000L, fullscreenRetryDelayMs(1))
        assertEquals(32_000L, fullscreenRetryDelayMs(2))
        assertEquals(64_000L, fullscreenRetryDelayMs(3))
        assertNull(fullscreenRetryDelayMs(4))
    }

    @Test
    fun primaryLoadSuccessNeverRequestsFallback() {
        val requested = mutableListOf<String>()
        val started = Ads.loadAppOpenAdSequentially(listOf("applovin", "admob")) { network, _ ->
            requested.add(network)
            true
        }

        assertTrue(started)
        assertEquals(listOf("applovin"), requested)
    }

    @Test
    fun primaryAsyncFailureTriggersFallbackOnce() {
        val requested = mutableListOf<String>()
        var failPrimary: (() -> Unit)? = null

        val started = Ads.loadAppOpenAdSequentially(listOf("applovin", "admob")) { network, onFail ->
            requested.add(network)
            if (network == "applovin") {
                failPrimary = onFail
            }
            true
        }

        assertTrue(started)
        assertEquals(listOf("applovin"), requested)

        failPrimary?.invoke()
        failPrimary?.invoke() // duplicate failure callback must not trigger fallback twice
        assertEquals(listOf("applovin", "admob"), requested)
    }

    @Test
    fun primarySyncFailureImmediatelyTriesFallback() {
        val requested = mutableListOf<String>()
        val started = Ads.loadAppOpenAdSequentially(listOf("applovin", "admob")) { network, _ ->
            requested.add(network)
            network == "admob"
        }

        assertTrue(started)
        assertEquals(listOf("applovin", "admob"), requested)
    }

    @Test
    fun returnsFalseWhenAllNetworksFailToStart() {
        val requested = mutableListOf<String>()
        val started = Ads.loadAppOpenAdSequentially(listOf("applovin", "admob")) { network, _ ->
            requested.add(network)
            false
        }

        assertFalse(started)
        assertEquals(listOf("applovin", "admob"), requested)
    }
}
