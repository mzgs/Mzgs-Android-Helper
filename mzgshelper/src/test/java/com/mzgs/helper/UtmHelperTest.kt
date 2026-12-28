package com.mzgs.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UtmHelperTest {

    @Test
    fun parseStandardAndEncodedUtmParameters() {
        val raw =
            "utm_source=google&utm_medium=cpc&utm_campaign=spring%20sale&utm_term=music+app&utm_content=banner%2Ftop"
        assertEquals(
            UtmInfo(
                source = "google",
                medium = "cpc",
                campaign = "spring sale",
                term = "music app",
                content = "banner/top",
                rawReferrer = raw,
            ),
            parseUtmReferrer(raw),
        )
    }

    @Test
    fun parseDoubleEncodedAndEdgeCaseReferrers() {
        val doubleEncoded =
            "utm_source%3Dfacebook%26utm_medium%3Dpaid_social%26utm_campaign%3Dsummer%25202026"
        assertEquals(
            UtmInfo(
                source = "facebook",
                medium = "paid_social",
                campaign = "summer 2026",
                rawReferrer = doubleEncoded,
            ),
            parseUtmReferrer(doubleEncoded),
        )

        val edge =
            "?UTM_SOURCE=&utm_source=tiktok&utm_source=ignored&utm_content=a=b&gclid=xyz&broken&&utm_campaign=100%off"
        assertEquals(
            UtmInfo(
                source = "tiktok",
                campaign = "100%off",
                content = "a=b",
                rawReferrer = edge,
            ),
            parseUtmReferrer(edge),
        )

        assertEquals(UtmInfo(), parseUtmReferrer(""))
        assertEquals(UtmInfo(rawReferrer = "   "), parseUtmReferrer("   "))
    }

    @Test
    fun fetchCachesSuccessDeduplicatesInFlightAndRetriesAfterFailure() {
        var cachedRaw: String? = null
        val fetcher = UtmReferrerFetcher(
            readCachedRaw = { cachedRaw },
            writeCachedRaw = { cachedRaw = it },
        )

        assertNull(fetcher.getCached())

        // Failed request is not cached and unblocks callers with null.
        var failedResult: UtmInfo? = UtmInfo(source = "sentinel")
        fetcher.fetch(onResult = { failedResult = it }) { complete -> complete(null) }
        assertNull(failedResult)
        assertNull(fetcher.getCached())

        // Throwing request fails gracefully and resets in-flight state.
        var threwResult: UtmInfo? = UtmInfo(source = "sentinel")
        fetcher.fetch(onResult = { threwResult = it }) { throw IllegalStateException("boom") }
        assertNull(threwResult)

        // Concurrent calls share one request; throwing callback does not block siblings.
        var requestCount = 0
        var pendingComplete: ((String?) -> Unit)? = null
        val received = mutableListOf<UtmInfo?>()
        fetcher.fetch(onResult = { throw RuntimeException("callback boom") }) { complete ->
            requestCount++
            pendingComplete = complete
        }
        fetcher.fetch(onResult = { received += it }) { _ ->
            requestCount++
        }
        assertEquals(1, requestCount)

        val raw = "utm_source=google-play&utm_medium=organic"
        val complete = requireNotNull(pendingComplete)
        complete(raw)
        complete("utm_source=duplicate_ignored") // Duplicate completion is ignored.

        val expected = UtmInfo(source = "google-play", medium = "organic", rawReferrer = raw)
        assertEquals(listOf<UtmInfo?>(expected), received)
        assertEquals(expected, fetcher.getCached())

        // Cached value returns immediately without starting another Play Store request.
        var cachedCallbackResult: UtmInfo? = null
        fetcher.fetch(onResult = { cachedCallbackResult = it }) { _ ->
            requestCount++
        }
        assertEquals(1, requestCount)
        assertEquals(expected, cachedCallbackResult)
    }

    @Test
    fun emptySuccessfulReferrerIsCached() {
        var cachedRaw: String? = null
        val fetcher = UtmReferrerFetcher(
            readCachedRaw = { cachedRaw },
            writeCachedRaw = { cachedRaw = it },
        )

        var requestCount = 0
        fetcher.fetch { complete ->
            requestCount++
            complete("")
        }
        var secondResult: UtmInfo? = null
        fetcher.fetch(onResult = { secondResult = it }) { _ ->
            requestCount++
        }

        assertEquals(1, requestCount)
        assertEquals(UtmInfo(), fetcher.getCached())
        assertEquals(UtmInfo(), secondResult)
    }
}
