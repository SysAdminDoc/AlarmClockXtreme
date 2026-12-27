package com.sysadmindoc.alarmclock.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.net.Uri
import androidx.annotation.StringRes
import com.sysadmindoc.alarmclock.R

/**
 * Handles manufacturer-specific battery optimization detection and guidance.
 * Many OEMs (Samsung, Xiaomi, OnePlus, Huawei, Tecno) aggressively kill background apps
 * beyond stock Android's Doze behavior, breaking alarm delivery.
 *
 * Reference: https://dontkillmyapp.com
 */
object ManufacturerCompat {

    private const val ACTION_MOTOROLA_COVER_DISPLAY_APPS =
        "com.motorola.intent.action.MANAGE_APP_CLI_ACCESSES"

    /** Platform-neutral description of one best-effort OEM settings target. */
    data class SettingsIntentSpec(
        val action: String? = null,
        val packageName: String? = null,
        val componentPackage: String? = null,
        val componentClass: String? = null,
        val intExtras: Map<String, Int> = emptyMap()
    ) {
        fun toIntent(): Intent {
            val intent = if (action == null) Intent() else Intent(action)
            packageName?.let { intent.setPackage(it) }
            if (componentPackage != null && componentClass != null) {
                intent.component = ComponentName(componentPackage, componentClass)
            }
            intExtras.forEach { (key, value) -> intent.putExtra(key, value) }
            return intent
        }
    }

    data class BatteryGuidance(
        val manufacturer: String,
        // An id: this is a plain object with no Context, and the title is a
        // heading on the readiness card.
        @StringRes val titleRes: Int,
        /** The steps as string resource ids, in order. */
        val stepRes: List<Int>,
        /** Vendor-specific DontKillMyApp page with up-to-date remediation. */
        val dontKillMyAppUrl: String,
        /** Best-effort vendor settings candidates; every launch has a generic fallback. */
        val settingsIntents: List<SettingsIntentSpec> = emptyList()
    )

    fun getManufacturer(): String = Build.MANUFACTURER.lowercase()

    /**
     * True when this OEM is known to kill background apps beyond stock Doze.
     * Derived from [getGuidance] so the two can never drift — every flagged OEM
     * always has actionable steps (guarded by ManufacturerCompatTest).
     */
    fun needsBatteryGuidance(manufacturer: String = getManufacturer()): Boolean =
        getGuidance(manufacturer) != null

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    /**
     * Motorola's list of apps allowed on a flip phone's outer display, or null
     * on a phone without that screen. An app that isn't on the list can't open
     * there, and can't even see that the display exists.
     */
    fun coverDisplaySettings(context: Context): Intent? =
        Intent(ACTION_MOTOROLA_COVER_DISPLAY_APPS)
            .takeIf { it.resolveActivity(context.packageManager) != null }

    /**
     * OEM activity names are undocumented and change between vendor releases.
     * Keep this list best-effort, retain the generic Android fallback, and keep
     * the public DontKillMyApp guide available when a candidate is stale.
     */
    fun openBatterySettings(context: Context): Boolean {
        getGuidance()?.settingsIntents?.forEach { candidate ->
            val launched = runCatching {
                context.startActivity(
                    candidate.toIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.isSuccess
            if (launched) return true
        }
        return requestBatteryOptimizationExemption(context)
    }

    fun requestBatteryOptimizationExemption(context: Context): Boolean {
        try {
            if (!isIgnoringBatteryOptimizations(context)) {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                return true
            }
            return true
        } catch (e: Exception) {
            // Fallback to general battery settings if direct request fails
            try {
                val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
                return true
            } catch (_: Exception) {
                return false
            }
        }
    }

    fun getGuidance(manufacturer: String = getManufacturer()): BatteryGuidance? {
        // Some makers report the whole company, "INFINIX MOBILITY LIMITED".
        val maker = manufacturer.trim().lowercase().substringBefore(' ')
        return when (maker) {
            "samsung" -> BatteryGuidance(
                manufacturer = "Samsung",
                titleRes = R.string.oem_samsung_title,
                stepRes = listOf(
                    R.string.oem_samsung_step_open_battery,
                    R.string.oem_samsung_step_usage_limits,
                    R.string.oem_samsung_step_never_sleeping,
                    R.string.oem_samsung_step_add_app
                ),
                dontKillMyAppUrl = "https://dontkillmyapp.com/samsung",
                settingsIntents = listOf(
                    SettingsIntentSpec(
                        action = "com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY",
                        packageName = "com.samsung.android.lool",
                        intExtras = mapOf("activity_type" to 2)
                    )
                )
            )
            "xiaomi", "redmi", "poco" -> BatteryGuidance(
                manufacturer = "Xiaomi",
                titleRes = R.string.oem_xiaomi_title,
                stepRes = listOf(
                    R.string.oem_xiaomi_step_manage_apps,
                    R.string.oem_xiaomi_step_tap_app,
                    R.string.oem_xiaomi_step_autostart,
                    R.string.oem_xiaomi_step_no_restrictions,
                    // Without these two the alarm sounds but its screen never opens.
                    R.string.oem_xiaomi_step_lock_screen,
                    R.string.oem_xiaomi_step_pop_up
                ),
                dontKillMyAppUrl = "https://dontkillmyapp.com/xiaomi",
                settingsIntents = listOf(
                    componentIntent(
                        "com.miui.securitycenter",
                        "com.miui.permcenter.autostart.AutoStartManagementActivity"
                    ),
                    SettingsIntentSpec(
                        action = "miui.intent.action.OP_AUTO_START",
                        packageName = "com.miui.securitycenter"
                    )
                )
            )
            "oneplus" -> BatteryGuidance(
                manufacturer = "OnePlus",
                titleRes = R.string.oem_oneplus_title,
                stepRes = listOf(
                    R.string.oem_oneplus_step_optimization,
                    R.string.oem_step_find_app,
                    R.string.oem_oneplus_step_dont_optimize
                ),
                dontKillMyAppUrl = "https://dontkillmyapp.com/oneplus",
                settingsIntents = listOf(
                    componentIntent(
                        "com.oneplus.security",
                        "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"
                    ),
                    componentIntent(
                        "com.android.settings",
                        "com.android.settings.Settings\$HighPowerApplicationsActivity"
                    )
                )
            )
            "huawei", "honor" -> BatteryGuidance(
                manufacturer = "Huawei",
                titleRes = R.string.oem_huawei_title,
                stepRes = listOf(
                    R.string.oem_huawei_step_app_launch,
                    R.string.oem_step_find_app,
                    R.string.oem_huawei_step_manage_automatically,
                    R.string.oem_huawei_step_three_toggles
                ),
                dontKillMyAppUrl = "https://dontkillmyapp.com/huawei"
            )
            "oppo", "realme" -> BatteryGuidance(
                manufacturer = maker.replaceFirstChar { it.uppercase() },
                titleRes = R.string.oem_coloros_title,
                stepRes = listOf(
                    R.string.oem_coloros_step_battery_management,
                    R.string.oem_step_find_app,
                    R.string.oem_coloros_step_allow_background,
                    R.string.oem_coloros_step_dont_optimize
                ),
                dontKillMyAppUrl = "https://dontkillmyapp.com/$maker",
                settingsIntents = colorOsStartupIntents()
            )
            "vivo", "iqoo" -> BatteryGuidance(
                manufacturer = "Vivo",
                titleRes = R.string.oem_vivo_title,
                stepRes = listOf(
                    R.string.oem_vivo_step_background_power,
                    R.string.oem_vivo_step_allow_high_power,
                    R.string.oem_vivo_step_auto_start
                ),
                dontKillMyAppUrl = "https://dontkillmyapp.com/vivo",
                settingsIntents = listOf(
                    componentIntent(
                        "com.vivo.permissionmanager",
                        "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
                    ),
                    componentIntent(
                        "com.iqoo.secure",
                        "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"
                    ),
                    componentIntent(
                        "com.iqoo.secure",
                        "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"
                    )
                )
            )
            // One company and one battery manager. Its app freezer leaves alone
            // package names holding "alarm" or "clock", so the application id
            // must never change.
            "tecno", "infinix", "itel" -> BatteryGuidance(
                manufacturer = maker.replaceFirstChar { it.uppercase() },
                titleRes = R.string.oem_tecno_title,
                stepRes = listOf(
                    R.string.oem_tecno_step_battery_lab,
                    R.string.oem_tecno_step_power_saving,
                    R.string.oem_tecno_step_phone_master,
                    R.string.oem_tecno_step_allow_background
                ),
                // The guide has one page for the three of them.
                dontKillMyAppUrl = "https://dontkillmyapp.com/tecno"
            )
            else -> null
        }
    }

    private fun colorOsStartupIntents(): List<SettingsIntentSpec> = listOf(
        componentIntent(
            "com.coloros.safecenter",
            "com.coloros.safecenter.permission.startup.StartupAppListActivity"
        ),
        componentIntent(
            "com.coloros.safecenter",
            "com.coloros.safecenter.startupapp.StartupAppListActivity"
        ),
        componentIntent(
            "com.oppo.safe",
            "com.oppo.safe.permission.startup.StartupAppListActivity"
        ),
        componentIntent(
            "com.coloros.safecenter",
            "com.coloros.safecenter.permission.startupmanager.StartupAppListActivity"
        )
    )

    private fun componentIntent(packageName: String, className: String): SettingsIntentSpec =
        SettingsIntentSpec(
            componentPackage = packageName,
            componentClass = className
        )

    fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return try {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }
}
