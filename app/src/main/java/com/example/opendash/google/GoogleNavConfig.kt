package com.example.opendash.google

import android.content.Context

/** Which engine draws the dash map and provides guidance. */
enum class MapEngine { GOOGLE, OFFLINE }

/** Google map picture. Satellite is Google's hybrid type, so road names stay visible. */
enum class DashMapType(val google: Int) {
    NORMAL(com.google.android.gms.maps.GoogleMap.MAP_TYPE_NORMAL),
    SATELLITE(com.google.android.gms.maps.GoogleMap.MAP_TYPE_HYBRID),
}

/**
 * Rider-supplied Google Navigation SDK settings, stored on-device only.
 *
 * The API key is the rider's own (Google Cloud project with the Navigation SDK
 * enabled). It is entered in Settings and is never part of the source or the APK.
 */
class GoogleNavConfig private constructor(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("google_nav", Context.MODE_PRIVATE)

    var apiKey: String
        get() = prefs.getString(KEY_API, "").orEmpty()
        set(v) = prefs.edit().putString(KEY_API, v.trim()).apply()

    var engine: MapEngine
        get() = runCatching { MapEngine.valueOf(prefs.getString(KEY_ENGINE, null) ?: "") }
            .getOrDefault(MapEngine.GOOGLE)
        set(v) = prefs.edit().putString(KEY_ENGINE, v.name).apply()

    /** Night colours on the dash map: easier on the eyes and on the TFT in the dark. */
    var nightMap: Boolean
        get() = prefs.getBoolean(KEY_NIGHT, false)
        set(v) = prefs.edit().putBoolean(KEY_NIGHT, v).apply()

    var mapType: DashMapType
        get() = runCatching { DashMapType.valueOf(prefs.getString(KEY_TYPE, null) ?: "") }
            .getOrDefault(DashMapType.NORMAL)
        set(v) = prefs.edit().putString(KEY_TYPE, v.name).apply()

    /** Zoom the dash map out as the bike goes faster. */
    var speedZoom: Boolean
        get() = prefs.getBoolean(KEY_SPEED_ZOOM, true)
        set(v) = prefs.edit().putBoolean(KEY_SPEED_ZOOM, v).apply()

    /**
     * The rider accepted Google's terms in Google's own dialog. Kept here because the SDK
     * can later answer "not accepted"; the SDK still does its own check when a ride starts.
     */
    var termsAccepted: Boolean
        get() = prefs.getBoolean(KEY_TERMS, false)
        set(v) = prefs.edit().putBoolean(KEY_TERMS, v).apply()

    val hasKey: Boolean get() = apiKey.isNotBlank()

    companion object {
        private const val KEY_API = "api_key"
        private const val KEY_ENGINE = "engine"
        private const val KEY_NIGHT = "night_map"
        private const val KEY_TYPE = "map_type"
        private const val KEY_SPEED_ZOOM = "speed_zoom"
        private const val KEY_TERMS = "terms_accepted"

        @Volatile private var instance: GoogleNavConfig? = null
        fun get(context: Context): GoogleNavConfig =
            instance ?: synchronized(this) {
                instance ?: GoogleNavConfig(context).also { instance = it }
            }
    }
}
