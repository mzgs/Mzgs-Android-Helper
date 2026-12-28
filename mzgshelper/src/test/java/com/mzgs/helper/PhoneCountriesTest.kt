package com.mzgs.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneCountriesTest {

    @Test
    fun ignoresLocaleWhenSimOrNetworkCountryIsPresent() {
        assertEquals(
            listOf("ZA"),
            resolvePhoneCountries(simCountry = "za", networkCountry = "za", localeCountry = "US"),
        )
        assertEquals(
            listOf("ZA"),
            resolvePhoneCountries(simCountry = "za", networkCountry = "", localeCountry = "GB"),
        )
        assertEquals(
            listOf("DE"),
            resolvePhoneCountries(simCountry = null, networkCountry = "de", localeCountry = "US"),
        )
        assertEquals(
            listOf("ZA", "US"),
            resolvePhoneCountries(simCountry = "za", networkCountry = "us", localeCountry = "GB"),
        )
    }

    @Test
    fun fallsBackToLocaleWhenTelephonyCountriesAreMissing() {
        assertEquals(
            listOf("US"),
            resolvePhoneCountries(simCountry = null, networkCountry = "", localeCountry = "us"),
        )
        assertEquals(
            listOf("GB"),
            resolvePhoneCountries(simCountry = "  ", networkCountry = " ", localeCountry = "gb"),
        )
        assertEquals(
            emptyList<String>(),
            resolvePhoneCountries(simCountry = null, networkCountry = null, localeCountry = ""),
        )
    }

    @Test
    fun fetchesIpCountryInWhitelistModeEvenWhenInitiallyNotAllowed() {
        assertTrue(shouldFetchIpCountry(onlyFreeMusic = true, isAllowedCountry = false, ipCountry = null))
        assertTrue(shouldFetchIpCountry(onlyFreeMusic = true, isAllowedCountry = true, ipCountry = null))
        assertTrue(shouldFetchIpCountry(onlyFreeMusic = false, isAllowedCountry = true, ipCountry = null))
        assertFalse(shouldFetchIpCountry(onlyFreeMusic = false, isAllowedCountry = false, ipCountry = null))
        assertFalse(shouldFetchIpCountry(onlyFreeMusic = true, isAllowedCountry = false, ipCountry = "ZA"))
    }

    @Test
    fun bannerRetryBackoffIsBounded() {
        assertEquals(30_000L, bannerRetryDelayMs(0))
        assertEquals(60_000L, bannerRetryDelayMs(1))
        assertEquals(120_000L, bannerRetryDelayMs(2))
        assertNull(bannerRetryDelayMs(3))
        assertNull(bannerRetryDelayMs(-1))
    }
}
