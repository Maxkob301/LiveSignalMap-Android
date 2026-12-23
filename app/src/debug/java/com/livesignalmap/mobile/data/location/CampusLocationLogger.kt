package com.livesignalmap.mobile.data.location

import android.util.Log
import com.livesignalmap.mobile.domain.model.CampusLocationCheck
import com.livesignalmap.mobile.domain.model.LocalOnlyReason

internal fun campusLocationDiagnostics(): CampusLocationDiagnostics = CampusLocationLogger

private object CampusLocationLogger : CampusLocationDiagnostics {
    private const val TAG = "CampusLocation"

    override fun provider(provider: String, enabled: Boolean) {
        Log.d(TAG, "provider=$provider enabled=$enabled")
    }

    override fun candidate(provider: String, elapsed: Long, age: Long, fix: CampusFix, check: CampusLocationCheck) {
        val distance = StromynkaCampusZone.boundaryDistanceMeters(fix)
        Log.d(
            TAG,
            "provider=$provider elapsedMs=$elapsed ageMs=$age accuracyM=${fix.accuracyMeters} " +
                "boundaryM=$distance status=${check.status} reason=${check.reason}"
        )
    }

    override fun failure(provider: String, elapsed: Long, reason: LocalOnlyReason) {
        Log.d(TAG, "provider=$provider elapsedMs=$elapsed reason=$reason")
    }

    override fun finished(elapsed: Long, check: CampusLocationCheck) {
        Log.d(TAG, "elapsedMs=$elapsed status=${check.status} reason=${check.reason}")
    }
}
