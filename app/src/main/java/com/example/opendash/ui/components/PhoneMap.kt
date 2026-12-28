package com.example.opendash.ui.components

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.opendash.dash.nav.GeoPoint
import com.example.opendash.google.DashMapType
import com.example.opendash.google.GoogleNavConfig
import com.example.opendash.google.GoogleNavEngine
import com.example.opendash.google.MapEngine
import com.example.opendash.util.DebugLog
import com.example.opendash.util.NetState
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.PolylineOptions
import com.google.android.libraries.navigation.NavigationView
import kotlinx.coroutines.delay

/**
 * The map on the phone's own screen. Google Maps when the rider has chosen Google and
 * saved a key, otherwise the keyless OpenFreeMap map in [OpenDashMap].
 */
@Composable
fun PhoneMap(
    riderLat: Double?,
    riderLng: Double?,
    dest: Pair<Double, Double>?,
    routePoints: List<GeoPoint>,
    hasLocationPermission: Boolean,
    modifier: Modifier = Modifier,
    fitRoute: Boolean = false,
    navMode: Boolean = false,
    riderBearing: Float = 0f,
    navZoom: Int = 17,
) {
    val context = LocalContext.current
    val config = remember { GoogleNavConfig.get(context) }
    // Opened without internet, Google would stay blank: use the offline map until it returns.
    // Once Google's map is open, a later drop is left to Google.
    val online by NetState.online.collectAsState()
    var hadInternet by remember { mutableStateOf(online) }
    LaunchedEffect(online) { if (online) hadInternet = true }
    val wantGoogle = config.engine == MapEngine.GOOGLE && config.hasKey && hadInternet
    // Why Google's map is not on screen, shown over the map instead of failing silently.
    var problem by remember(wantGoogle) { mutableStateOf<String?>(null) }
    val mapView = remember(wantGoogle) {
        if (!wantGoogle) null else runCatching {
            // The key must reach the SDK before its first map is created.
            GoogleNavEngine.get(context.applicationContext as Application).applyKey()
            openGoogleMap(context)
        }.onFailure {
            problem = "Google map did not open: ${it.message ?: it.javaClass.simpleName}"
            DebugLog.w("PhoneMap") { "Google map unavailable: $it" }
        }.getOrNull()
    }

    if (mapView == null) {
        Box(modifier) {
            OpenDashMap(
                riderLat, riderLng, dest, routePoints, hasLocationPermission,
                Modifier.fillMaxSize(), fitRoute, navMode, riderBearing,
            )
            problem?.let { MapProblem(it, Modifier.align(Alignment.Center)) }
        }
        return
    }

    var map by remember { mutableStateOf<GoogleMap?>(null) }
    var type by remember { mutableStateOf(config.mapType) }

    // Stop drawing while the phone is locked or another app is in front.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(mapView, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.resume()
                Lifecycle.Event.ON_PAUSE -> mapView.pause()
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        mapView.ready { map = it }
        onDispose {
            map = null
            lifecycle.removeObserver(observer)
            runCatching { mapView.close() }
        }
    }

    // A key Google refuses leaves the map blank without any callback, so watch for the first draw.
    var drawn by remember(mapView) { mutableStateOf(false) }
    LaunchedEffect(map) {
        val m = map ?: return@LaunchedEffect
        m.setOnMapLoadedCallback { drawn = true; problem = null; DebugLog.i("PhoneMap") { "Google map drawn" } }
        delay(15_000)
        if (!drawn) {
            problem = "Google has not drawn the map. Check the internet, and that Google accepts the API key."
            DebugLog.w("PhoneMap") { "Google map not drawn after 15 s" }
        }
    }

    LaunchedEffect(map, type, hasLocationPermission) {
        map?.let { setUp(it, type, hasLocationPermission) }
    }

    // Route line and destination pin.
    LaunchedEffect(map, routePoints, dest) {
        val m = map ?: return@LaunchedEffect
        runCatching {
            m.clear()
            if (routePoints.size >= 2) m.addPolyline(
                PolylineOptions().addAll(routePoints.map { LatLng(it.lat, it.lng) })
                    .color(0xFF4285F4.toInt()).width(14f)
            )
            dest?.let { m.addMarker(MarkerOptions().position(LatLng(it.first, it.second))) }
        }
    }

    // Camera: whole route on the planning screen, tilted and turning with the bike on a ride.
    LaunchedEffect(map, riderLat, riderLng, riderBearing, navMode, navZoom, fitRoute, routePoints, dest) {
        val m = map ?: return@LaunchedEffect
        // Fitting a route needs the map to have been laid out.
        while (mapView.view.width == 0) delay(50)
        runCatching {
            when {
                fitRoute && routePoints.size >= 2 -> {
                    val b = LatLngBounds.Builder()
                    routePoints.forEach { b.include(LatLng(it.lat, it.lng)) }
                    m.animateCamera(CameraUpdateFactory.newLatLngBounds(b.build(), 110))
                }
                riderLat != null && riderLng != null -> m.animateCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder().target(LatLng(riderLat, riderLng))
                            .zoom(if (navMode) navZoom.toFloat() else 15.5f)
                            .tilt(if (navMode) 50f else 0f)
                            .bearing(if (navMode) riderBearing else 0f)
                            .build()
                    ),
                    600, null,
                )
                dest != null -> m.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(LatLng(dest.first, dest.second), 13f)
                )
            }
        }
    }

    Box(modifier) {
        AndroidView(factory = { mapView.view }, modifier = Modifier.fillMaxSize())
        FilledTonalButton(
            onClick = {
                type = if (type == DashMapType.NORMAL) DashMapType.SATELLITE else DashMapType.NORMAL
                config.mapType = type
                GoogleNavEngine.get(context.applicationContext as Application).applyMapType()
            },
            modifier = Modifier.align(Alignment.CenterEnd),
        ) { Text(if (type == DashMapType.NORMAL) "Satellite" else "Map", fontSize = 11.sp) }
        problem?.let { MapProblem(it, Modifier.align(Alignment.Center)) }
    }
}

/** The two views Google's SDK offers for a map, behind one set of calls. */
private interface GoogleMapHost {
    val view: View
    fun ready(onMap: (GoogleMap) -> Unit)
    fun resume()
    fun pause()
    fun close()
}

/**
 * The plain map view, or the navigation one if that refuses to open: the key is typed in
 * by the rider, and the plain view may only look for a key built into the app.
 */
private fun openGoogleMap(context: Context): GoogleMapHost = runCatching<GoogleMapHost> {
    val v = MapView(context)
    v.onCreate(null); v.onStart()
    object : GoogleMapHost {
        override val view = v
        override fun ready(onMap: (GoogleMap) -> Unit) = v.getMapAsync { onMap(it) }
        override fun resume() = v.onResume()
        override fun pause() = v.onPause()
        override fun close() { v.onPause(); v.onStop(); v.onDestroy() }
    }
}.onSuccess { DebugLog.i("PhoneMap") { "Opened plain MapView" } }.getOrElse { first ->
    DebugLog.w("PhoneMap") { "Plain MapView failed: $first" }
    val v = NavigationView(context)
    v.onCreate(null); v.onStart()
    v.setNavigationUiEnabled(false)
    DebugLog.i("PhoneMap") { "Opened NavigationView" }
    object : GoogleMapHost {
        override val view = v
        override fun ready(onMap: (GoogleMap) -> Unit) = v.getMapAsync { onMap(it) }
        override fun resume() = v.onResume()
        override fun pause() = v.onPause()
        override fun close() { v.onPause(); v.onStop(); v.onDestroy() }
    }
}

@Composable
private fun MapProblem(text: String, modifier: Modifier) {
    Text(
        text, color = Color.White, fontSize = 12.sp,
        modifier = modifier.padding(24.dp).background(Color(0xCC000000)).padding(10.dp),
    )
}

@SuppressLint("MissingPermission")
private fun setUp(map: GoogleMap, type: DashMapType, locationAllowed: Boolean) {
    runCatching { map.mapType = type.google }
    runCatching { map.isTrafficEnabled = true }
    runCatching { map.uiSettings.isMyLocationButtonEnabled = false }
    if (locationAllowed) runCatching { map.isMyLocationEnabled = true }
}
