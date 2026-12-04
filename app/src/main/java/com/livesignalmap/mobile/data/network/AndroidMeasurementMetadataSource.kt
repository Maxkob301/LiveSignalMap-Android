package com.livesignalmap.mobile.data.network

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.SupplicantState
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.location.LocationManagerCompat
import com.livesignalmap.mobile.domain.model.MeasurementMetadata
import com.livesignalmap.mobile.domain.model.NetworkState
import com.livesignalmap.mobile.domain.model.NetworkTransport
import com.livesignalmap.mobile.domain.service.MeasurementMetadataSource
import com.livesignalmap.mobile.domain.service.MeasurementMetadataSource.Session
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class AndroidMeasurementMetadataSource(context: Context) : MeasurementMetadataSource {
    private val context = context.applicationContext
    private val connectivity = checkNotNull(
        this.context.getSystemService(ConnectivityManager::class.java)
    )

    override suspend fun <T> withSession(
        network: NetworkState,
        operation: suspend (Session) -> T
    ): T = when {
        network.transport == NetworkTransport.WIFI && Build.VERSION.SDK_INT >= 31 ->
            observeWifi(network, operation)
        network.transport == NetworkTransport.WIFI ->
            observeSnapshots({ readLegacyWifi(network, it) }, operation)
        network.transport == NetworkTransport.CELLULAR && Build.VERSION.SDK_INT >= 30 ->
            observeMobile(network, operation)
        else -> operation { MeasurementMetadata() }
    }

    @RequiresApi(31)
    private suspend fun <T> observeWifi(
        expected: NetworkState,
        operation: suspend (Session) -> T
    ): T {
        val observation = MeasurementMetadataObservation()
        return withWifiObservation(expected, observation) {
            observation.captureInitial()
            operation {
                // Повторная подписка даёт финальный WifiInfo, включая доступный BSSID.
                // Основной callback остаётся активным и фиксирует промежуточные события.
                withWifiObservation(expected, observation) { received ->
                    val result = observation.verify()
                    when {
                        !received || activeNetwork(expected, NetworkCapabilities.TRANSPORT_WIFI) == null ->
                            MeasurementMetadata()
                        result.bssid != null && !canReadBssid() ->
                            result.copy(bssid = null, rssi = null)
                        else -> result
                    }
                }
            }
        }
    }

    @RequiresApi(31)
    private suspend fun <T> withWifiObservation(
        expected: NetworkState,
        observation: MeasurementMetadataObservation,
        operation: suspend (received: Boolean) -> T
    ): T {
        val firstWifiInfo = CompletableDeferred<Unit>()
        val callback = object : ConnectivityManager.NetworkCallback(
            ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO
        ) {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                if (network.networkHandle != expected.networkId) return

                val info = capabilities.transportInfo as? WifiInfo
                observation.recordWifi(
                    info?.bssid?.takeIf { canReadBssid() },
                    info?.rssi
                )
                if (info != null) firstWifiInfo.complete(Unit)
            }

            override fun onLost(network: Network) {
                if (network.networkHandle == expected.networkId) {
                    observation.recordWifi(null, null)
                }
            }
        }

        try {
            connectivity.registerDefaultNetworkCallback(callback)
        } catch (_: SecurityException) {
            return operation(false)
        }

        try {
            val received = withTimeoutOrNull(WIFI_SNAPSHOT_TIMEOUT_MS) { firstWifiInfo.await() }
            return operation(received != null)
        } finally {
            connectivity.unregisterNetworkCallback(callback)
        }
    }

    // На API 26–30 два снимка могут пропустить кратковременный роуминг между ними.
    private suspend fun <T> observeSnapshots(
        read: (MeasurementMetadataObservation) -> Unit,
        operation: suspend (Session) -> T
    ): T {
        val observation = MeasurementMetadataObservation()
        read(observation)
        observation.captureInitial()
        return operation {
            read(observation)
            observation.verify()
        }
    }

    @Suppress("DEPRECATION")
    private fun readLegacyWifi(expected: NetworkState, observation: MeasurementMetadataObservation) {
        val network = activeNetwork(expected, NetworkCapabilities.TRANSPORT_WIFI)
        val info = network?.let {
            try {
                context.getSystemService(WifiManager::class.java)?.connectionInfo
            } catch (_: SecurityException) {
                null
            }
        }?.takeIf {
            it.supplicantState == SupplicantState.COMPLETED &&
                activeNetwork(expected, NetworkCapabilities.TRANSPORT_WIFI) == network
        }
        observation.recordWifi(info?.bssid?.takeIf { canReadBssid() }, info?.rssi)
    }

    @RequiresApi(30)
    private suspend fun <T> observeMobile(
        expected: NetworkState,
        operation: suspend (Session) -> T
    ): T = coroutineScope {
        val observation = MeasurementMetadataObservation()
        readMobile(expected, observation)
        observation.captureInitial()

        // Слушатель активной подписки требует READ_PHONE_STATE. Здесь читаем снимки
        // только во время замера, поэтому переключение между чтениями может быть пропущено.
        val polling = launch {
            while (true) {
                delay(MOBILE_SAMPLE_INTERVAL_MS)
                readMobile(expected, observation)
            }
        }
        try {
            operation {
                readMobile(expected, observation)
                observation.verify()
            }
        } finally {
            polling.cancel()
        }
    }

    @RequiresApi(30)
    private fun readMobile(expected: NetworkState, observation: MeasurementMetadataObservation) {
        val network = activeNetwork(expected, NetworkCapabilities.TRANSPORT_CELLULAR)
        val subscriptionId = network?.let { activeDataSubscription() }
        val operator = subscriptionId?.let { id ->
            try {
                context.getSystemService(TelephonyManager::class.java)
                    ?.createForSubscriptionId(id)
                    ?.networkOperatorName
            } catch (_: SecurityException) {
                null
            } catch (_: UnsupportedOperationException) {
                null
            }
        }

        if (network == null || activeNetwork(expected, NetworkCapabilities.TRANSPORT_CELLULAR) != network) {
            observation.recordMobile(null, null)
            return
        }

        val latestSubscription = activeDataSubscription()
        observation.recordMobile(subscriptionId, operator.takeIf { latestSubscription == subscriptionId })
        if (latestSubscription != subscriptionId) {
            observation.recordMobile(latestSubscription, null)
        }
    }

    @RequiresApi(30)
    private fun activeDataSubscription(): Int? = try {
        SubscriptionManager.getActiveDataSubscriptionId().takeIf { it >= 0 }
    } catch (_: SecurityException) {
        null
    } catch (_: UnsupportedOperationException) {
        null
    }

    private fun activeNetwork(expected: NetworkState, transport: Int): Network? {
        val network = connectivity.activeNetwork?.takeIf { it.networkHandle == expected.networkId }
            ?: return null
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return null
        return network.takeIf {
            capabilities.hasTransport(transport) &&
                !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                connectivity.activeNetwork == network
        }
    }

    private fun canReadBssid(): Boolean = try {
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED &&
            context.getSystemService(LocationManager::class.java)?.let {
                LocationManagerCompat.isLocationEnabled(it)
            } == true
    } catch (_: SecurityException) {
        false
    }

    private companion object {
        const val WIFI_SNAPSHOT_TIMEOUT_MS = 1_000L
        const val MOBILE_SAMPLE_INTERVAL_MS = 500L
    }
}
