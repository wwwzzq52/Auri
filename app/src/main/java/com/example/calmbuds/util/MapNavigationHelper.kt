package com.example.calmbuds.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

data class ExternalMapApp(
    val id: String,
    val displayName: String,
    val coordLabel: String,
    val packageName: String?
)

/**
 * Launches ANY major Chinese map app (Amap, Baidu, Tencent, Huawei Petal) or universal geo:
 * map chooser with the exact coordinate datum each provider expects (GCJ-02 / BD-09 / WGS-84).
 */
object MapNavigationHelper {

    val AMAP = ExternalMapApp("amap", "高德地图", "GCJ-02 精准坐标", "com.autonavi.minimap")
    val BAIDU = ExternalMapApp("baidu", "百度地图", "BD-09 精准坐标", "com.baidu.BaiduMap")
    val TENCENT = ExternalMapApp("tencent", "腾讯地图", "GCJ-02 精准坐标", "com.tencent.map")
    val PETAL = ExternalMapApp("petal", "华为花瓣地图", "GCJ-02 精准坐标", "com.huawei.maps.app")
    val SYSTEM_GEO = ExternalMapApp("geo", "其他地图（系统选择）", "通用 geo: 协议", null)

    private val KNOWN_CHINA_MAPS = listOf(AMAP, BAIDU, TENCENT, PETAL)

    fun getInstalledMapApps(context: Context): List<ExternalMapApp> {
        val pm = context.packageManager
        val installed = KNOWN_CHINA_MAPS.filter { app ->
            val pkg = app.packageName ?: return@filter false
            isPackageInstalled(pm, pkg)
        }
        return installed + SYSTEM_GEO
    }

    fun launchMap(
        context: Context,
        app: ExternalMapApp,
        wgsLat: Double,
        wgsLng: Double,
        label: String
    ): Boolean {
        val encoded = Uri.encode(label)
        val (gcjLat, gcjLng) = CoordTransform.wgs84ToGcj02(wgsLat, wgsLng)
        val (bdLat, bdLng) = CoordTransform.wgs84ToBd09(wgsLat, wgsLng)

        val specificIntent: Intent? = when (app.id) {
            AMAP.id -> Intent(
                Intent.ACTION_VIEW,
                Uri.parse("androidamap://viewMap?sourceApplication=Auri&poiname=$encoded&lat=$gcjLat&lon=$gcjLng&dev=0")
            ).setPackage(AMAP.packageName)

            BAIDU.id -> Intent(
                Intent.ACTION_VIEW,
                Uri.parse("baidumap://map/marker?location=$bdLat,$bdLng&title=$encoded&content=Auri耳机位置&coord_type=bd09ll&src=andr.auri.find")
            ).setPackage(BAIDU.packageName)

            TENCENT.id -> Intent(
                Intent.ACTION_VIEW,
                Uri.parse("qqmap://map/marker?marker=coord:$gcjLat,$gcjLng;title:$encoded&referer=Auri")
            ).setPackage(TENCENT.packageName)

            PETAL.id -> Intent(
                Intent.ACTION_VIEW,
                Uri.parse("geo:$gcjLat,$gcjLng?q=$gcjLat,$gcjLng($encoded)")
            ).setPackage(PETAL.packageName)

            else -> null
        }

        if (specificIntent != null) {
            specificIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching {
                context.startActivity(specificIntent)
                true
            }.getOrDefault(false)
            if (ok) return true
        }

        // Universal geo: fallback (uses GCJ-02 inside mainland China for domestic ROM map apps)
        val (geoLat, geoLng) = if (CoordTransform.isInChina(wgsLat, wgsLng)) gcjLat to gcjLng else wgsLat to wgsLng
        val geoIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("geo:$geoLat,$geoLng?q=$geoLat,$geoLng($encoded)")
        )
        val chooser = Intent.createChooser(geoIntent, "选择地图应用导航").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    private fun isPackageInstalled(pm: PackageManager, packageName: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            true
        }.getOrDefault(false)
    }
}
