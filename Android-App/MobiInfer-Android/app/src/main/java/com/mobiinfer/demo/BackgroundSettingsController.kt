package com.mobiinfer.demo

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton

/**
 * Binds the shared "Background running" section on ModelManagerActivity.
 *
 * Purely surfaces system-settings shortcuts and live status checks (battery
 * optimization exemption, startup management manual confirmation, and
 * notification permission). It intentionally starts no foreground service,
 * registers no boot receiver, and never touches model or generation lifecycles.
 */
internal class BackgroundSettingsController(private val activity: ModelManagerActivity) {

    private val prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val tvSummary: TextView = activity.findViewById(R.id.tv_background_summary)
    private val rowAutorun: LinearLayout = activity.findViewById(R.id.row_background_autorun)
    private val btnAutorun: MaterialButton = activity.findViewById(R.id.btn_background_autorun)
    private val rowBattery: LinearLayout = activity.findViewById(R.id.row_background_battery)
    private val btnBattery: MaterialButton = activity.findViewById(R.id.btn_background_battery)
    private val tvBatteryDesc: TextView = activity.findViewById(R.id.tv_background_battery_desc)
    private val rowNotification: LinearLayout = activity.findViewById(R.id.row_background_notification)
    private val btnNotification: MaterialButton = activity.findViewById(R.id.btn_background_notification)
    private val tvNotificationDesc: TextView = activity.findViewById(R.id.tv_background_notification_desc)
    private val btnGuide: MaterialButton = activity.findViewById(R.id.btn_background_guide)
    private val cbConfirmed: CheckBox = activity.findViewById(R.id.cb_background_confirmed)

    private var bindingUi = false
    private var guideDialog: AlertDialog? = null

    init {
        // Clicks are handled once on the row container; disable child button click handling.
        for (button in listOf(btnAutorun, btnBattery, btnNotification)) {
            button.isClickable = false
            button.isFocusable = false
        }
        rowAutorun.setOnClickListener { openStartupSettings() }
        rowBattery.setOnClickListener { openBatterySettings() }
        rowNotification.setOnClickListener { openNotificationSettings() }
        btnGuide.setOnClickListener { showGuideDialog() }
        cbConfirmed.setOnCheckedChangeListener { _, isChecked ->
            if (!bindingUi) {
                prefs.edit().putBoolean(KEY_STARTUP_CONFIRMED, isChecked).apply()
                refresh()
            }
        }
        refresh()
    }

    fun refresh() {
        if (activity.isFinishing || activity.isDestroyed) return

        val batteryExempt = isBatteryExempt()
        val notificationsAllowed = NotificationManagerCompat.from(activity).areNotificationsEnabled()
        val confirmed = prefs.getBoolean(KEY_STARTUP_CONFIRMED, false)

        val batteryShort = activity.getString(
            if (batteryExempt) R.string.background_battery_exempt_short
            else R.string.background_battery_not_exempt_short,
        )
        val confirmedShort = activity.getString(
            if (confirmed) R.string.background_confirmed_short
            else R.string.background_unconfirmed_short,
        )
        val notifShort = activity.getString(
            if (notificationsAllowed) R.string.background_allowed_short
            else R.string.background_not_allowed_short,
        )
        tvSummary.text = activity.getString(
            R.string.background_summary_format,
            batteryShort,
            confirmedShort,
            notifShort,
        )

        tvBatteryDesc.setText(
            if (batteryExempt) R.string.background_battery_desc_exempt
            else R.string.background_battery_desc_not_exempt,
        )
        tvBatteryDesc.setTextColor(
            ContextCompat.getColor(
                activity,
                if (batteryExempt) R.color.settings_running_text else R.color.settings_text_secondary,
            ),
        )
        btnBattery.setText(
            if (batteryExempt) R.string.background_action_manage
            else R.string.background_action_close_opt,
        )

        tvNotificationDesc.setText(
            if (notificationsAllowed) R.string.background_notification_desc_allowed
            else R.string.background_notification_desc_not_allowed,
        )
        tvNotificationDesc.setTextColor(
            ContextCompat.getColor(
                activity,
                if (notificationsAllowed) R.color.settings_running_text else R.color.settings_text_secondary,
            ),
        )
        btnNotification.setText(
            if (notificationsAllowed) R.string.background_action_manage
            else R.string.background_action_go,
        )

        bindingUi = true
        try {
            cbConfirmed.isChecked = confirmed
        } finally {
            bindingUi = false
        }
    }

    fun onDestroy() {
        guideDialog?.dismiss()
        guideDialog = null
    }

    private fun isBatteryExempt(): Boolean {
        val powerManager = activity.getSystemService(PowerManager::class.java) ?: return false
        return try {
            powerManager.isIgnoringBatteryOptimizations(activity.packageName)
        } catch (e: RuntimeException) {
            false
        }
    }

    private fun openStartupSettings() {
        val vendor = VendorBackgroundSettings.vendorKey(Build.MANUFACTURER, Build.BRAND)
        for (target in VendorBackgroundSettings.startupCandidates(vendor)) {
            val intent = Intent()
                .setComponent(ComponentName(target.packageName, target.className))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (tryStart(intent)) return
        }
        openAppDetails(showFallbackToast = true)
    }

    private fun openBatterySettings() {
        if (!isBatteryExempt()) {
            val directRequest = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.fromParts("package", activity.packageName, null),
            )
            if (tryStart(directRequest)) return
        }
        if (tryStart(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) return
        openAppDetails(showFallbackToast = false)
    }

    private fun openNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName)
        if (tryStart(intent)) return
        openAppDetails(showFallbackToast = false)
    }

    private fun openAppDetails(showFallbackToast: Boolean) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", activity.packageName, null),
        )
        if (!tryStart(intent)) {
            toast(R.string.background_open_failed, Toast.LENGTH_LONG)
        } else if (showFallbackToast) {
            toast(R.string.background_startup_fallback_toast, Toast.LENGTH_LONG)
        }
    }

    private fun showGuideDialog() {
        guideDialog?.dismiss()
        guideDialog = null

        val density = activity.resources.displayMetrics.density
        fun Int.dp(): Int = (this * density).toInt()

        val vendorKey = VendorBackgroundSettings.vendorKey(Build.MANUFACTURER, Build.BRAND)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val padH = 20.dp()
            setPadding(padH, 4.dp(), padH, 8.dp())
        }

        val deviceView = TextView(activity).apply {
            text = activity.getString(
                R.string.background_guide_device_format,
                "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            )
            textSize = 14f
            setTextColor(ContextCompat.getColor(activity, R.color.settings_text_primary))
        }
        content.addView(deviceView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = 12.dp() })

        val bodyView = TextView(activity).apply {
            setText(VendorBackgroundSettings.guideBodyRes(vendorKey))
            textSize = 14f
            setLineSpacing(0f, 1.2f)
            setTextIsSelectable(true)
            setTextColor(ContextCompat.getColor(activity, R.color.settings_text_primary))
        }
        content.addView(bodyView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))

        val scrollView = ScrollView(activity).apply { addView(content) }
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.background_guide_dialog_title)
            .setView(scrollView)
            .setPositiveButton(R.string.background_guide_open_app_details) { d, _ ->
                d.dismiss()
                openAppDetails(showFallbackToast = false)
            }
            .setNegativeButton(R.string.background_guide_close, null)
            .create()
        dialog.setOnDismissListener { if (guideDialog === dialog) guideDialog = null }
        guideDialog = dialog
        try {
            dialog.show()
        } catch (e: WindowManager.BadTokenException) {
            guideDialog = null
        }
    }

    private fun tryStart(intent: Intent): Boolean {
        return try {
            activity.startActivity(intent)
            true
        } catch (e: RuntimeException) {
            // Covers ActivityNotFoundException, SecurityException, IllegalArgumentException.
            false
        }
    }

    private fun toast(resId: Int, duration: Int) {
        Toast.makeText(activity, resId, duration).show()
    }

    private companion object {
        const val PREFS_NAME = "background_settings_prefs"
        const val KEY_STARTUP_CONFIRMED = "startup_confirmed"
    }
}
