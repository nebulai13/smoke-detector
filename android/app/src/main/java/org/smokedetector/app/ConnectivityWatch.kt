package org.smokedetector.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * "The connection is back" (the web's `online` event) for the offline start and the auto sync. Emits when the default
 * network becomes **validated** after it was not: a captive portal's Wi-Fi is a network, but not one that reaches the
 * server, and the system marks it validated only once it does. Registered once for the whole process.
 */
class ConnectivityWatch(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val back = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Emits once each time the connection comes back. Nothing is replayed to a late collector. */
    val connectionBack: Flow<Unit> = back.asSharedFlow()

    @Volatile
    private var online = validated(manager.getNetworkCapabilities(manager.activeNetwork))

    fun start() {
        manager.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    val now = validated(capabilities)
                    if (now && !online) back.tryEmit(Unit)
                    online = now
                }

                override fun onLost(network: Network) {
                    online = false
                }
            },
        )
    }

    private fun validated(capabilities: NetworkCapabilities?): Boolean =
        capabilities != null &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}
