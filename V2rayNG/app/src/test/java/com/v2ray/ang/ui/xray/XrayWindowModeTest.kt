package com.v2ray.ang.ui.xray

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XrayWindowModeTest {
    @Test fun phonePortraitIsNormal() =
        assertEquals(XrayLayoutMode.Normal, xrayLayoutModeFor(412f, 915f))

    @Test fun phoneLandscapeIsCompact() =
        assertEquals(XrayLayoutMode.Compact, xrayLayoutModeFor(915f, 412f))

    @Test fun tabletPortraitIsNormal() =
        assertEquals(XrayLayoutMode.Normal, xrayLayoutModeFor(800f, 1280f))

    @Test fun tabletLandscapeIsLandscape() =
        assertEquals(XrayLayoutMode.Landscape, xrayLayoutModeFor(1280f, 800f))

    @Test fun splitScreenShortIsCompact() =
        assertEquals(XrayLayoutMode.Compact, xrayLayoutModeFor(412f, 450f))

    @Test fun narrowTallSplitIsCompact() =
        assertEquals(XrayLayoutMode.Compact, xrayLayoutModeFor(360f, 590f))

    @Test fun zeroSizeIsNormal() =
        assertEquals(XrayLayoutMode.Normal, xrayLayoutModeFor(0f, 0f))

    @Test fun expandedWidthThreshold() {
        assertFalse(xrayIsExpandedWidth(839f))
        assertTrue(xrayIsExpandedWidth(840f))
    }

    @Test fun contentWidthCaps() {
        assertEquals(840f, xrayDimensFor(XrayLayoutMode.Normal).contentMaxWidth.value)
        assertEquals(1200f, xrayDimensFor(XrayLayoutMode.Landscape).contentMaxWidth.value)
    }
}
