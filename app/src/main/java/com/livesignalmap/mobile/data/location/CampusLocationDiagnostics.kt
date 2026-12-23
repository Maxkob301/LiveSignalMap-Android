package com.livesignalmap.mobile.data.location

import com.livesignalmap.mobile.domain.model.CampusLocationCheck
import com.livesignalmap.mobile.domain.model.LocalOnlyReason

internal interface CampusLocationDiagnostics {
    fun provider(provider: String, enabled: Boolean)
    fun candidate(provider: String, elapsed: Long, age: Long, fix: CampusFix, check: CampusLocationCheck)
    fun failure(provider: String, elapsed: Long, reason: LocalOnlyReason)
    fun finished(elapsed: Long, check: CampusLocationCheck)
}
