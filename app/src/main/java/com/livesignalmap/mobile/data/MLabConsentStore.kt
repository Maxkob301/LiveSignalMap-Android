package com.livesignalmap.mobile.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class MLabConsentStore(
    readVersion: () -> Int? = { null },
    private val persistVersion: (Int?) -> Unit = {},
    private val noticeVersion: Int = CURRENT_NOTICE_VERSION
) {
    private val remembered = MutableStateFlow(readVersion() == noticeVersion)
    val isRemembered = remembered.asStateFlow()

    @Synchronized
    internal fun remember() {
        persistVersion(noticeVersion)
        remembered.value = true
    }

    @Synchronized
    internal fun revoke() {
        persistVersion(null)
        remembered.value = false
    }

    companion object {
        // Increment when the M-Lab disclosure or linked terms change.
        const val CURRENT_NOTICE_VERSION = 1
    }
}
