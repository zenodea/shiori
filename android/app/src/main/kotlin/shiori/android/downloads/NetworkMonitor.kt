package shiori.android.downloads

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.runningFold

internal enum class NetworkState { NONE, METERED, UNMETERED }

/** The network this app may use right now; none while the system blocks it (Data Saver, Doze). */
internal class NetworkMonitor(context: Context) {
    private val _state = MutableStateFlow(NetworkState.NONE)
    val state: StateFlow<NetworkState> = _state

    init {
        context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            private var capabilities: NetworkCapabilities? = null
            private var blocked = false

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                capabilities = networkCapabilities
                update()
            }

            override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
                this.blocked = blocked
                update()
            }

            override fun onLost(network: Network) {
                capabilities = null
                update()
            }

            private fun update() {
                val now = capabilities
                _state.value = when {
                    // Not validated: a router without a line, or a sign-in page that answers for every site.
                    blocked || now == null || !CONNECTED.all(now::hasCapability) -> NetworkState.NONE
                    now.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) -> NetworkState.UNMETERED
                    else -> NetworkState.METERED
                }
            }
        })
    }

    private companion object {
        val CONNECTED = listOf(NetworkCapabilities.NET_CAPABILITY_INTERNET, NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}

/** Counts how often there is a network again after there was none. */
internal fun Flow<NetworkState>.returns(): Flow<Int> =
    map { it != NetworkState.NONE }.distinctUntilChanged().drop(1).filter { it }.runningFold(0) { count, _ -> count + 1 }
