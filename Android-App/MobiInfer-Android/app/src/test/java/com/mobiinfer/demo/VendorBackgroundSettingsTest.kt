package com.mobiinfer.demo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VendorBackgroundSettingsTest {

    @Test
    fun vendorKeyRecognizesVendorsAndAliasesCaseInsensitively() {
        assertEquals("honor", VendorBackgroundSettings.vendorKey("HONOR", "Magic"))
        assertEquals("honor", VendorBackgroundSettings.vendorKey("HONOR", "BKQ-AN80"))
        assertEquals("huawei", VendorBackgroundSettings.vendorKey("HUAWEI", "Mate"))
        assertEquals("xiaomi", VendorBackgroundSettings.vendorKey("Xiaomi", "14"))
        assertEquals("xiaomi", VendorBackgroundSettings.vendorKey("Redmi", "Note"))
        assertEquals("xiaomi", VendorBackgroundSettings.vendorKey("POCO", "F6"))
        assertEquals("oppo", VendorBackgroundSettings.vendorKey("OPPO", "Find"))
        assertEquals("oppo", VendorBackgroundSettings.vendorKey("OnePlus", "12"))
        assertEquals("oppo", VendorBackgroundSettings.vendorKey("realme", "GT"))
        assertEquals("vivo", VendorBackgroundSettings.vendorKey("vivo", "X100"))
        assertEquals("vivo", VendorBackgroundSettings.vendorKey("iQOO", "12"))
        assertEquals("samsung", VendorBackgroundSettings.vendorKey("samsung", "SM-S928"))
        assertEquals("meizu", VendorBackgroundSettings.vendorKey("Meizu", "21"))
        assertEquals("stock", VendorBackgroundSettings.vendorKey("Google", "Pixel 9"))
        assertEquals("stock", VendorBackgroundSettings.vendorKey("", ""))
    }

    @Test
    fun honorAndHuaweiCandidatesDoNotMixPackages() {
        val honor = VendorBackgroundSettings.startupCandidates("honor")
        assertEquals(1, honor.size)
        assertEquals("com.hihonor.systemmanager", honor[0].packageName)
        assertTrue(honor[0].className.endsWith("StartupNormalAppListActivity"))

        val huawei = VendorBackgroundSettings.startupCandidates("huawei")
        assertEquals(1, huawei.size)
        assertEquals("com.huawei.systemmanager", huawei[0].packageName)
        assertTrue(huawei[0].className.endsWith("StartupNormalAppListActivity"))
    }

    @Test
    fun vendorCandidatesHaveExpectedFallbackBreadth() {
        assertEquals(
            "com.miui.securitycenter",
            VendorBackgroundSettings.startupCandidates("xiaomi").single().packageName,
        )
        val oppo = VendorBackgroundSettings.startupCandidates("oppo")
        assertTrue(oppo.size >= 4)
        assertTrue(oppo.any { it.packageName == "com.oplus.safecenter" })
        assertTrue(VendorBackgroundSettings.startupCandidates("vivo").size >= 3)
        assertTrue(VendorBackgroundSettings.startupCandidates("samsung").size >= 2)
        assertTrue(VendorBackgroundSettings.startupCandidates("meizu").size >= 2)
        assertTrue(VendorBackgroundSettings.startupCandidates("stock").isEmpty())
        assertTrue(VendorBackgroundSettings.startupCandidates("unknown").isEmpty())
    }

    @Test
    fun guideBodyResourcesMapExplicitlyWithoutReflection() {
        val keys = listOf("honor", "huawei", "xiaomi", "oppo", "vivo", "samsung", "meizu", "stock")
        val mapped = keys.map { VendorBackgroundSettings.guideBodyRes(it) }
        assertTrue(mapped.all { it != 0 })
        assertEquals(keys.size, mapped.toSet().size)
        assertNotEquals(
            VendorBackgroundSettings.guideBodyRes("honor"),
            VendorBackgroundSettings.guideBodyRes("stock"),
        )
    }
}
