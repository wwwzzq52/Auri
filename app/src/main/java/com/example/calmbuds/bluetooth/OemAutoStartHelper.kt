package com.example.calmbuds.bluetooth

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Routes users directly to their Android brand's exact Auto-Start & Background Popup settings
 * (Xiaomi HyperOS/MIUI, OPPO/OnePlus/Realme ColorOS, vivo/iQOO OriginOS, Huawei/Honor HarmonyOS,
 * Samsung OneUI) so headset open-case desktop popups work reliably without opening the app first.
 */
object OemAutoStartHelper {

    fun getBrandGuidance(): String {
        val brand = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        return when {
            "xiaomi" in brand || "redmi" in brand || "poco" in brand ->
                "小米 / 红米：请开启「自启动」和「后台弹出界面」，并将省电策略设为「无限制」"
            "oppo" in brand || "realme" in brand || "oneplus" in brand ->
                "OPPO / 真我 / 一加：请开启「允许自启动」与「允许完全后台行为」"
            "vivo" in brand || "iqoo" in brand ->
                "vivo / iQOO：请开启「自启动」、「后台弹出界面」和「允许后台高耗电」"
            "huawei" in brand || "honor" in brand ->
                "华为 / 荣耀：请在应用启动管理中改为「手动管理」，并全部勾选三个开关"
            "samsung" in brand ->
                "三星：请在电池设置中将聆光设为「不受限制」"
            else ->
                "请在系统应用权限中开启「允许自启动」与「电池无限制」"
        }
    }

    fun openOemBackgroundSettings(context: Context) {
        val brand = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        val pkg = context.packageName
        val candidates = mutableListOf<Intent>()

        when {
            "xiaomi" in brand || "redmi" in brand || "poco" in brand -> {
                // Xiaomi HyperOS / MIUI Permission Editor (contains 后台弹出界面 + 自启动!)
                candidates += Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                    putExtra("extra_pkgname", pkg)
                }
                candidates += Intent().setComponent(
                    ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
                )
            }
            "oppo" in brand || "realme" in brand || "oneplus" in brand -> {
                candidates += Intent().setComponent(
                    ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")
                )
                candidates += Intent().setComponent(
                    ComponentName("com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity")
                )
                candidates += Intent().setComponent(
                    ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity")
                )
            }
            "vivo" in brand || "iqoo" in brand -> {
                candidates += Intent().setComponent(
                    ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
                )
                candidates += Intent().setComponent(
                    ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager")
                )
                candidates += Intent().setComponent(
                    ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity")
                )
            }
            "huawei" in brand || "honor" in brand -> {
                candidates += Intent().setComponent(
                    ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
                )
                candidates += Intent().setComponent(
                    ComponentName("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
                )
                candidates += Intent().setComponent(
                    ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity")
                )
            }
        }

        // Universal fallback: App Details page (contains Battery / Permissions / Auto-start on all brands)
        candidates += Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$pkg")
        )
        candidates += Intent(Settings.ACTION_SETTINGS)

        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val launched = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) return
        }
    }
}
