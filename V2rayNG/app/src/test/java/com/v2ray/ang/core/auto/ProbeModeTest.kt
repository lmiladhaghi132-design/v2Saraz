package com.v2ray.ang.core.auto

import org.junit.Assert.assertEquals
import org.junit.Test

class ProbeModeTest {
    @Test
    fun defaultsToLegacyAndParsesKnownValuesCaseInsensitively() {
        assertEquals(ProbeMode.LEGACY, HealthCheckConfig().probeMode)
        assertEquals(ProbeMode.LEGACY, ProbeMode.from("legacy"))
        assertEquals(ProbeMode.WARM, ProbeMode.from("warm"))
    }

    @Test
    fun unknownValuesFallBackToLegacy() {
        assertEquals(ProbeMode.LEGACY, ProbeMode.from("unknown"))
        assertEquals(ProbeMode.LEGACY, ProbeMode.from(null))
    }
}
