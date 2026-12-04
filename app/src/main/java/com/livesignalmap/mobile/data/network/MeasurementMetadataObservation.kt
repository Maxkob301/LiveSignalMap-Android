package com.livesignalmap.mobile.data.network

import com.livesignalmap.mobile.domain.exception.NetworkChangedException
import com.livesignalmap.mobile.domain.model.MeasurementMetadata
import java.util.Locale

internal class MeasurementMetadataObservation {
    private val bssid = Identity<String>()
    private val subscription = Identity<Int>()
    private val operator = Identity<String>()
    private var latestRssi: Int? = null
    private var initialRssi: Int? = null

    @Synchronized
    fun recordWifi(rawBssid: String?, rssi: Int?) {
        bssid.record(normalizeBssid(rawBssid))
        latestRssi = rssi?.takeIf { it in -126..0 }
    }

    @Synchronized
    fun recordMobile(subscriptionId: Int?, operatorName: String?) {
        subscription.record(subscriptionId)
        operator.record(operatorName?.trim()?.takeIf { subscriptionId != null && it.isNotEmpty() })
    }

    @Synchronized
    fun captureInitial() {
        bssid.captureInitial()
        subscription.captureInitial()
        operator.captureInitial()
        initialRssi = latestRssi
    }

    @Synchronized
    fun verify(): MeasurementMetadata {
        if (bssid.changed || subscription.changed || operator.changed) {
            throw NetworkChangedException()
        }

        return MeasurementMetadata(
            bssid = bssid.verified,
            rssi = initialRssi.takeIf { latestRssi != null && !bssid.lost },
            operator = operator.verified.takeIf { subscription.verified != null }
        )
    }

    private class Identity<T : Any> {
        private var lastKnown: T? = null
        private var latest: T? = null
        private var initial: T? = null
        var changed = false
            private set
        var lost = false
            private set

        val verified: T? get() = initial.takeUnless { lost }

        fun record(value: T?) {
            latest = value
            if (value == null) {
                if (initial != null) lost = true
                return
            }
            if (lastKnown != null && lastKnown != value) changed = true
            lastKnown = value
        }

        fun captureInitial() {
            initial = latest
        }
    }

    companion object {
        private val bssidFormat = Regex("([0-9a-f]{2}:){5}[0-9a-f]{2}")

        internal fun normalizeBssid(value: String?): String? =
            value?.lowercase(Locale.ROOT)?.takeIf {
                it != "02:00:00:00:00:00" &&
                    it != "00:00:00:00:00:00" &&
                    it != "ff:ff:ff:ff:ff:ff" &&
                    bssidFormat.matches(it)
            }
    }
}
