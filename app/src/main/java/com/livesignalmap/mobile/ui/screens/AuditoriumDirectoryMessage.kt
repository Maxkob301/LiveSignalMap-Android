package com.livesignalmap.mobile.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.ui.components.SignalNotice

@Composable
internal fun AuditoriumDirectoryMessage(notice: AuditoriumDirectoryNotice, onRetry: () -> Unit) {
    val message = when (notice) {
        AuditoriumDirectoryNotice.LOADING -> R.string.auditorium_directory_loading
        AuditoriumDirectoryNotice.FAILED -> R.string.auditorium_directory_failed
        AuditoriumDirectoryNotice.MISSING -> R.string.auditorium_directory_missing
    }
    val failed = notice == AuditoriumDirectoryNotice.FAILED
    SignalNotice(
        message = stringResource(message),
        isError = failed,
        actionLabel = if (failed) stringResource(R.string.auditorium_directory_retry) else null,
        onAction = onRetry
    )
}
