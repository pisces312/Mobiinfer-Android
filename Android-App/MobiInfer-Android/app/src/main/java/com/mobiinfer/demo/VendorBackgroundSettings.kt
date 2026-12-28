package com.mobiinfer.demo

import java.util.Locale

/**
 * Pure Kotlin lookup tables for vendor startup-management shortcuts and
 * brand-specific background setup guides. Kept free of Android framework
 * objects so it can be unit-tested on the JVM without Robolectric.
 */
internal object VendorBackgroundSettings {
    const val VENDOR_HONOR = "honor"
    const val VENDOR_HUAWEI = "huawei"
    const val VENDOR_XIAOMI = "xiaomi"
    const val VENDOR_OPPO = "oppo"
    const val VENDOR_VIVO = "vivo"
    const val VENDOR_SAMSUNG = "samsung"
    const val VENDOR_MEIZU = "meizu"
    const val VENDOR_STOCK = "stock"

    data class ComponentTarget(val packageName: String, val className: String)

    fun vendorKey(manufacturer: String, brand: String): String {
        val vendor = "$manufacturer $brand".lowercase(Locale.ROOT)
        return when {
            vendor.contains("honor") -> VENDOR_HONOR
            vendor.contains("huawei") -> VENDOR_HUAWEI
            vendor.contains("xiaomi") || vendor.contains("redmi") || vendor.contains("poco") -> VENDOR_XIAOMI
            vendor.contains("oppo") || vendor.contains("oneplus") || vendor.contains("realme") -> VENDOR_OPPO
            vendor.contains("vivo") || vendor.contains("iqoo") -> VENDOR_VIVO
            vendor.contains("samsung") -> VENDOR_SAMSUNG
            vendor.contains("meizu") -> VENDOR_MEIZU
            else -> VENDOR_STOCK
        }
    }

    fun startupCandidates(vendorKey: String): List<ComponentTarget> = when (vendorKey) {
        VENDOR_HONOR -> listOf(
            ComponentTarget(
                "com.hihonor.systemmanager",
                "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            ),
        )
        VENDOR_HUAWEI -> listOf(
            ComponentTarget(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            ),
        )
        VENDOR_XIAOMI -> listOf(
            ComponentTarget(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity",
            ),
        )
        VENDOR_OPPO -> listOf(
            ComponentTarget(
                "com.coloros.safecenter",
                "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            ),
            ComponentTarget(
                "com.oplus.safecenter",
                "com.oplus.safecenter.permission.startup.StartupAppListActivity",
            ),
            ComponentTarget(
                "com.coloros.safecenter",
                "com.coloros.safecenter.startupapp.StartupAppListActivity",
            ),
            ComponentTarget(
                "com.oppo.safe",
                "com.oppo.safe.permission.startup.StartupAppListActivity",
            ),
        )
        VENDOR_VIVO -> listOf(
            ComponentTarget(
                "com.vivo.permissionmanager",
                "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
            ),
            ComponentTarget(
                "com.iqoo.secure",
                "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
            ),
            ComponentTarget(
                "com.iqoo.secure",
                "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
            ),
        )
        VENDOR_SAMSUNG -> listOf(
            ComponentTarget(
                "com.samsung.android.lool",
                "com.samsung.android.sm.ui.battery.BatteryActivity",
            ),
            ComponentTarget(
                "com.samsung.android.lool",
                "com.samsung.android.sm.battery.ui.BatteryActivity",
            ),
        )
        VENDOR_MEIZU -> listOf(
            ComponentTarget("com.meizu.safe", "com.meizu.safe.permission.SmartBGActivity"),
            ComponentTarget("com.meizu.safe", "com.meizu.safe.security.SHOW_APPSEC"),
        )
        else -> emptyList()
    }

    fun guideBodyRes(vendorKey: String): Int = when (vendorKey) {
        VENDOR_HONOR -> R.string.background_guide_body_honor
        VENDOR_HUAWEI -> R.string.background_guide_body_huawei
        VENDOR_XIAOMI -> R.string.background_guide_body_xiaomi
        VENDOR_OPPO -> R.string.background_guide_body_oppo
        VENDOR_VIVO -> R.string.background_guide_body_vivo
        VENDOR_SAMSUNG -> R.string.background_guide_body_samsung
        VENDOR_MEIZU -> R.string.background_guide_body_meizu
        else -> R.string.background_guide_body_stock
    }
}
