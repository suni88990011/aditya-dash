package com.example.opendash.util

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether any network has working internet. The dash's own WiFi never counts: Android
 * marks a network as validated only after reaching the internet through it.
 */
object NetState {
    private val _online = MutableStateFlow(true)
    val online = _online.asStateFlow()

    private val working = HashSet<Network>()

    @SuppressLint("MissingPermission")
    fun init(context: Context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        // If the check itself fails, stay "online" so nothing is ever held back by it.
        runCatching {
            _online.value = isWorking(cm.getNetworkCapabilities(cm.activeNetwork))
            cm.registerNetworkCallback(
                NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
                object : ConnectivityManager.NetworkCallback() {
                    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
                        update { if (isWorking(caps)) working.add(network) else working.remove(network) }
                    override fun onLost(network: Network) = update { working.remove(network) }
                },
            )
        }.onFailure { _online.value = true }
    }

    private fun update(change: () -> Unit) = synchronized(working) {
        change()
        _online.value = working.isNotEmpty()
    }

    private fun isWorking(caps: NetworkCapabilities?): Boolean =
        caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}
