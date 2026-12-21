package com.rayneodex

import org.junit.Assert.assertEquals
import org.junit.Test

class TempsTest {
    @Test
    fun readsCurrentValuesNotCachedOnes() {
        val dump = """
            Cached temperatures:
            	Temperature{mValue=36.1, mType=0, mName=AP, mStatus=0}
            Current temperatures from HAL:
            	Temperature{mValue=32.4, mType=0, mName=AP, mStatus=0}
            	Temperature{mValue=31.2, mType=3, mName=SKIN, mStatus=0}
            	Temperature{mValue=0.0, mType=2, mName=SUBBAT, mStatus=0}
            Temperature static thresholds from HAL:
            	TemperatureThreshold{mType=3, mName=SKIN, mHotThrottlingThresholds=[38.0]}
        """.trimIndent()
        assertEquals(mapOf("AP" to 32.4f, "SKIN" to 31.2f), Temps.parse(dump))
    }
}
