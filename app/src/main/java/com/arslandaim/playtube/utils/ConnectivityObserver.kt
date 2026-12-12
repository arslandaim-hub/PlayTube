/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.utils

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.arslandaim.playtube.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.shareIn
import javax.inject.Inject
import javax.inject.Singleton

interface ConnectivityObserver {
    fun observe(): Flow<Status>

    /** Synchronous snapshot of whether the default network currently has validated internet. */
    fun isConnectedNow(): Boolean = true

    enum class Status {
        Available, Unavailable, Losing, Lost
    }
}

@Singleton
class NetworkConnectivityObserver @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val applicationScope: CoroutineScope
) : ConnectivityObserver {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private fun hasValidatedInternet(capabilities: NetworkCapabilities?): Boolean {
        if (capabilities == null) return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
            !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
    }

    private fun hasUsableInternet(capabilities: NetworkCapabilities?): Boolean {
        if (capabilities == null) return false
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)) return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    override fun isConnectedNow(): Boolean {
        return runCatching {
            val active = connectivityManager.activeNetwork ?: return false
            val capabilities = connectivityManager.getNetworkCapabilities(active)
            hasUsableInternet(capabilities)
        }.getOrDefault(false)
    }

    private val sharedStatusFlow: Flow<ConnectivityObserver.Status> = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                super.onAvailable(network)
                val capabilities = runCatching {
                    connectivityManager.getNetworkCapabilities(network)
                }.getOrNull()
                if (capabilities == null || hasValidatedInternet(capabilities)) {
                    trySend(ConnectivityObserver.Status.Available)
                }
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                super.onCapabilitiesChanged(network, networkCapabilities)
                if (hasValidatedInternet(networkCapabilities)) {
                    trySend(ConnectivityObserver.Status.Available)
                } else if (!networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    trySend(ConnectivityObserver.Status.Lost)
                }
            }

            override fun onLosing(network: Network, maxMsToLive: Int) {
                super.onLosing(network, maxMsToLive)
                trySend(ConnectivityObserver.Status.Losing)
            }

            override fun onLost(network: Network) {
                super.onLost(network)
                // Guard against Wi-Fi <-> Cellular handoffs where another active network already took over.
                val stillConnected = runCatching {
                    val active = connectivityManager.activeNetwork
                    active != null && active != network &&
                        hasUsableInternet(connectivityManager.getNetworkCapabilities(active))
                }.getOrDefault(false)
                if (stillConnected) {
                    trySend(ConnectivityObserver.Status.Available)
                } else {
                    trySend(ConnectivityObserver.Status.Lost)
                }
            }

            override fun onUnavailable() {
                super.onUnavailable()
                trySend(ConnectivityObserver.Status.Unavailable)
            }
        }

        val registered = try {
            connectivityManager.registerDefaultNetworkCallback(callback)
            true
        } catch (e: Exception) {
            PTLog.w("ConnectivityObserver", "Failed to register default network callback: ${e.message}")
            false
        }

        trySend(
            if (isConnectedNow()) ConnectivityObserver.Status.Available
            else ConnectivityObserver.Status.Unavailable
        )

        awaitClose {
            if (registered) {
                runCatching {
                    connectivityManager.unregisterNetworkCallback(callback)
                }.onFailure {
                    PTLog.w("ConnectivityObserver", "Failed to unregister network callback: ${it.message}")
                }
            }
        }
    }
        .distinctUntilChanged()
        .shareIn(
            scope = applicationScope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000L),
            replay = 1
        )

    override fun observe(): Flow<ConnectivityObserver.Status> = sharedStatusFlow
}
