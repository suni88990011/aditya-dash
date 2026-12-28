package com.example.opendash.dash.nav

import android.content.Context
import com.example.opendash.util.DebugLog
import java.io.File
import java.util.Locale

/**
 * Keeps the last route fetched to each destination on the phone, so a trip to a place
 * planned before can start with no internet.
 */
object RouteStore {
    private const val TAG = "RouteStore"
    private const val MAX_ROUTES = 40
    /** Further than this from the saved line, the saved route is no help. */
    private const val MAX_JOIN_METERS = 2_000.0

    @Volatile private var dir: File? = null

    fun init(context: Context) { dir = File(context.filesDir, "routes") }

    fun save(to: GeoPoint, json: String) {
        val d = dir ?: return
        runCatching {
            d.mkdirs()
            val tmp = File(d, "route.tmp")
            tmp.writeText(json)
            tmp.renameTo(File(d, fileName(to)))
            d.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
                .sortedByDescending { it.lastModified() }.drop(MAX_ROUTES).forEach { it.delete() }
        }.onFailure { DebugLog.w(TAG) { "save failed: ${it.message}" } }
    }

    fun load(to: GeoPoint): String? = runCatching {
        dir?.let { File(it, fileName(to)) }?.takeIf { it.exists() }?.readText()
    }.getOrNull()

    /** About 10 m of rounding, so the same saved place always finds its route. */
    fun fileName(to: GeoPoint): String = String.format(Locale.US, "%.4f_%.4f.json", to.lat, to.lng)

    /** True when the rider is close enough to the saved line to follow it. */
    fun isUsable(from: GeoPoint, line: List<GeoPoint>): Boolean {
        for (i in 0 until line.size - 1) {
            val near = GeoPoint.projectOnSegment(from, line[i], line[i + 1]).first
            if (GeoPoint.distMeters(from, near) <= MAX_JOIN_METERS) return true
        }
        return false
    }
}
