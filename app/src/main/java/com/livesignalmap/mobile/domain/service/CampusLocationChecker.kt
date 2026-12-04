package com.livesignalmap.mobile.domain.service

import com.livesignalmap.mobile.domain.model.CampusLocationCheck

fun interface CampusLocationChecker {
    suspend fun check(): CampusLocationCheck
}
