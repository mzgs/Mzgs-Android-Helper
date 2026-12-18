package com.mzgs.helper

import com.google.android.gms.ads.AdValue
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class AdsRevenueListenerTest {

    @After
    fun tearDown() {
        Ads.setAdRevenueListener(null)
    }

    @Test
    fun listenerReceivesValidRevenueAndIgnoresInvalidSentinels() {
        val received = mutableListOf<AdRevenue>()
        Ads.setAdRevenueListener { received += it }

        val paid = AdRevenue(
            revenue = 0.0042,
            currency = "USD",
            network = "applovin",
            adSource = "AppLovin",
            adType = "interstitial",
            adUnitId = "unit-1",
            precision = "exact",
        )
        val zero = paid.copy(revenue = 0.0, network = "admob", precision = "unknown")

        Ads.notifyAdRevenue(paid)
        Ads.notifyAdRevenue(zero)
        Ads.notifyAdRevenue(paid.copy(revenue = -1.0))
        Ads.notifyAdRevenue(paid.copy(revenue = Double.NaN))
        Ads.notifyAdRevenue(paid.copy(revenue = Double.POSITIVE_INFINITY))
        Ads.notifyAdRevenue(paid.copy(revenue = Double.NEGATIVE_INFINITY))

        assertEquals(listOf(paid, zero), received)
    }

    @Test
    fun listenerCanBeReplacedAndCleared() {
        val first = mutableListOf<AdRevenue>()
        val second = mutableListOf<AdRevenue>()
        val sample = AdRevenue(
            revenue = 0.01,
            currency = "USD",
            network = "admob",
            adSource = "Google AdMob",
            adType = "banner",
            adUnitId = "banner-1",
            precision = "estimated",
        )

        Ads.setAdRevenueListener { first += it }
        Ads.notifyAdRevenue(sample)

        Ads.setAdRevenueListener { second += it }
        Ads.notifyAdRevenue(sample)

        Ads.setAdRevenueListener(null)
        Ads.notifyAdRevenue(sample)

        assertEquals(1, first.size)
        assertEquals(1, second.size)
    }

    @Test
    fun listenerExceptionDoesNotPropagate() {
        Ads.setAdRevenueListener { throw IllegalStateException("boom") }

        Ads.notifyAdRevenue(
            AdRevenue(
                revenue = 0.05,
                currency = "USD",
                network = "admob",
                adSource = "Google AdMob",
                adType = "rewarded",
                adUnitId = "rewarded-1",
                precision = "precise",
            ),
        )
    }

    @Test
    fun admobPrecisionMappingMatchesSdkConstants() {
        assertEquals("unknown", admobPrecisionName(AdValue.PrecisionType.UNKNOWN))
        assertEquals("estimated", admobPrecisionName(AdValue.PrecisionType.ESTIMATED))
        assertEquals(
            "publisher_provided",
            admobPrecisionName(AdValue.PrecisionType.PUBLISHER_PROVIDED),
        )
        assertEquals("precise", admobPrecisionName(AdValue.PrecisionType.PRECISE))
        assertEquals("unknown", admobPrecisionName(99))
    }
}
