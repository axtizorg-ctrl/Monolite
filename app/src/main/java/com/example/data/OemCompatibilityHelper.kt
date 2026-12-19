package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

enum class OemFamily(val displayName: String) {
    PIXEL_STOCK("Android"),
    SAMSUNG("Samsung One UI"),
    XIAOMI_HYPEROS("Xiaomi / HyperOS / MIUI"),
    ONEPLUS("OnePlus OxygenOS"),
    OPPO_REALME("OPPO / realme ColorOS"),
    VIVO_IQOO("Vivo / iQOO Funtouch"),
    MOTOROLA("Motorola"),
    NOTHING("Nothing OS"),
    TRANSSION("Infinix XOS / Tecno HiOS"),
    GENERIC("Android Device")
}

data class OemCompatibilityGuidance(
    val oemFamily: OemFamily = OemFamily.GENERIC,
    val title: String = "Device Shield Setup",
    val summary: String = "",
    val steps: List<String> = emptyList(),
    val needsRestrictedSettingsNote: Boolean = false,
    val isIgnoringBatteryOptimizations: Boolean = false,
    val hasNotificationPermission: Boolean = true
)

object OemCompatibilityHelper {

    fun detectOemFamily(
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty()
    ): OemFamily {
        val m = "${manufacturer.lowercase()} ${brand.lowercase()}"
        return when {
            "samsung" in m -> OemFamily.SAMSUNG
            "xiaomi" in m || "redmi" in m || "poco" in m -> OemFamily.XIAOMI_HYPEROS
            "oneplus" in m -> OemFamily.ONEPLUS
            "oppo" in m || "realme" in m -> OemFamily.OPPO_REALME
            "vivo" in m || "iqoo" in m -> OemFamily.VIVO_IQOO
            "infinix" in m || "tecno" in m || "itel" in m || "transsion" in m -> OemFamily.TRANSSION
            "motorola" in m || "moto" in m -> OemFamily.MOTOROLA
            "nothing" in m -> OemFamily.NOTHING
            "google" in m || "pixel" in m -> OemFamily.PIXEL_STOCK
            else -> OemFamily.GENERIC
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        return runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        }.getOrDefault(false)
    }

    fun buildGuidance(
        context: Context,
        isAccessibilityEnabled: Boolean
    ): OemCompatibilityGuidance {
        return guidanceFor(
            manufacturer = Build.MANUFACTURER.orEmpty(),
            brand = Build.BRAND.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            isAccessibilityEnabled = isAccessibilityEnabled,
            isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations(context),
            hasNotificationPermission = PomodoroAlertNotifier.hasNotificationPermission(context)
        )
    }

    fun guidanceFor(
        manufacturer: String,
        brand: String,
        sdkInt: Int,
        isAccessibilityEnabled: Boolean,
        isIgnoringBatteryOptimizations: Boolean,
        hasNotificationPermission: Boolean
    ): OemCompatibilityGuidance {
        val oem = detectOemFamily(manufacturer, brand)
        val needsRestricted = sdkInt >= Build.VERSION_CODES.TIRAMISU

        val oemSteps = when (oem) {
            OemFamily.SAMSUNG -> listOf(
                "Open Battery Settings -> set Monolite to Unrestricted.",
                "In Device Care -> Battery -> Background usage limits -> Never auto sleeping apps, add Monolite."
            )
            OemFamily.XIAOMI_HYPEROS -> listOf(
                "Open App Info -> enable Autostart.",
                "Set Battery saver -> No restrictions and enable 'Display pop-up windows while running in background'.",
                "In Recents, long-press Monolite and tap Lock so HyperOS/MIUI keeps Focus Shield running."
            )
            OemFamily.ONEPLUS -> listOf(
                "Open App Info -> Battery usage -> enable Allow foreground & background activity.",
                "Enable Auto-launch if available and lock Monolite in Recents."
            )
            OemFamily.OPPO_REALME -> listOf(
                "Open App Info -> Battery usage -> allow Auto-launch, Associated launch, and Background activity.",
                "Disable 'Pause app activity if unused' in App Info."
            )
            OemFamily.VIVO_IQOO -> listOf(
                "Open App Info -> Battery -> select High background power consumption.",
                "Enable Autostart in iManager / App permissions so Funtouch OS doesn't stop Focus Shield."
            )
            OemFamily.TRANSSION -> listOf(
                "Open Phone Master -> Auto-start Management -> allow Monolite.",
                "Set App Info -> Battery to Unrestricted so Power Marathon doesn't close Focus Shield."
            )
            OemFamily.MOTOROLA, OemFamily.NOTHING, OemFamily.PIXEL_STOCK, OemFamily.GENERIC -> listOf(
                "Open Battery Settings -> set Monolite to Unrestricted so Adaptive Battery keeps alerts & blocker steady."
            )
        }

        val allSteps = buildList {
            if (!isAccessibilityEnabled) {
                add("Enable Accessibility -> Downloaded apps -> Monolite Focus Shield.")
            }
            if (needsRestricted && !isAccessibilityEnabled) {
                add("Android 13+: If blocked by 'Restricted setting', open App Info -> ⋮ menu -> Allow restricted settings first.")
            }
            if (!isIgnoringBatteryOptimizations) {
                addAll(oemSteps)
            }
            if (!hasNotificationPermission && sdkInt >= Build.VERSION_CODES.TIRAMISU) {
                add("Allow Notifications so Pomodoro completion alerts appear reliably when minimized.")
            }
        }

        val summary = when {
            isAccessibilityEnabled && isIgnoringBatteryOptimizations && hasNotificationPermission ->
                "${oem.displayName} is configured for reliable focus shielding and timer alerts."
            !isAccessibilityEnabled ->
                "Enable Focus Shield on your ${oem.displayName} device so blocked apps pause for stacked time."
            else ->
                "Recommended ${oem.displayName} background & alert settings for uninterrupted timer and blocker behavior."
        }

        return OemCompatibilityGuidance(
            oemFamily = oem,
            title = "${oem.displayName} Setup Check",
            summary = summary,
            steps = allSteps,
            needsRestrictedSettingsNote = needsRestricted,
            isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
            hasNotificationPermission = hasNotificationPermission
        )
    }

    fun openAccessibilitySettingsSafely(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        launchWithFallback(context, intent)
    }

    fun openAppInfoSettingsSafely(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun openBatterySettingsSafely(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val batteryListIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (batteryListIntent.resolveActivity(context.packageManager) != null) {
                val started = runCatching { context.startActivity(batteryListIntent) }.isSuccess
                if (started) return
            }
        }
        openAppInfoSettingsSafely(context)
    }

    private fun launchWithFallback(context: Context, intent: Intent) {
        val started = if (intent.resolveActivity(context.packageManager) != null) {
            runCatching { context.startActivity(intent) }.isSuccess
        } else {
            false
        }
        if (!started) {
            openAppInfoSettingsSafely(context)
        }
    }
}
