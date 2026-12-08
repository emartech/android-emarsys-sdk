package com.emarsys.core.connection

import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.emarsys.core.Mockable
import com.emarsys.core.handler.ConcurrentHandlerHolder
import com.emarsys.core.util.AndroidVersionUtils

@Mockable
open class ConnectionWatchDog(
    inputContext: Context,
    private val concurrentHandlerHolder: ConcurrentHandlerHolder
) : ConnectivityManager.NetworkCallback() {
    private companion object {
        var receiver: BroadcastReceiver? = null
    }

    private val context = inputContext.applicationContext
    private val intentFilter = IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION)
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val networkRequest: NetworkRequest =
        NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .build()

    @Volatile
    private lateinit var connectionChangeListener: ConnectionChangeListener
    private var lastNotifiedConnection: Pair<ConnectionState, Boolean>? = null

    val connectionState: ConnectionState
        get() {
            return try {
                val activeNetwork =
                    connectivityManager.activeNetwork ?: return ConnectionState.DISCONNECTED
                val networkCapabilities =
                    connectivityManager.getNetworkCapabilities(activeNetwork)
                        ?: return ConnectionState.DISCONNECTED
                when {
                    networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> ConnectionState.CONNECTED
                    networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> ConnectionState.CONNECTED
                    networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> ConnectionState.CONNECTED
                    networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> ConnectionState.CONNECTED_MOBILE_DATA

                    else -> ConnectionState.DISCONNECTED
                }
            } catch (ignored: Exception) {
                ConnectionState.DISCONNECTED
            }
        }
    open val isConnected: Boolean
        get() {
            return try {
                val network = connectivityManager.activeNetwork ?: return false
                val networkCapabilities =
                    connectivityManager.getNetworkCapabilities(network) ?: return false
                networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                        networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            } catch (ignored: Exception) {
                false
            }
        }

    open fun registerReceiver(connectionChangeListener: ConnectionChangeListener) {
        this.connectionChangeListener = connectionChangeListener
        concurrentHandlerHolder.backgroundHandler.post {
            try {
                if (AndroidVersionUtils.isOreoOrAbove) {
                    connectivityManager.registerNetworkCallback(
                        networkRequest,
                        this,
                        concurrentHandlerHolder.coreHandler.handler
                    )
                } else {
                    if (receiver != null) {
                        receiver =
                            ConnectivityChangeReceiver(
                                connectionChangeListener,
                                this,
                                concurrentHandlerHolder
                            )
                        context.registerReceiver(receiver, intentFilter)
                    }
                }
            } catch (ignored: Exception) {
            }
        }
    }

    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
        super.onCapabilitiesChanged(network, networkCapabilities)
        val connection = connectionState to isConnected
        if (connection == lastNotifiedConnection) return
        lastNotifiedConnection = connection
        connectionChangeListener.onConnectionChanged(connection.first, connection.second)
    }
}