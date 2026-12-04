package com.livesignalmap.mobile.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.livesignalmap.mobile.R

@Composable
internal fun AuditoriumDirectoryMessage(notice: AuditoriumDirectoryNotice, onRetry: () -> Unit) {
    val message = when (notice) {
        AuditoriumDirectoryNotice.LOADING -> R.string.auditorium_directory_loading
        AuditoriumDirectoryNotice.FAILED -> R.string.auditorium_directory_failed
        AuditoriumDirectoryNotice.MISSING -> R.string.auditorium_directory_missing
    }
    Column {
        Text(stringResource(message))
        if (notice == AuditoriumDirectoryNotice.FAILED) {
            TextButton(onClick = onRetry) {
                Text(stringResource(R.string.auditorium_directory_retry))
            }
        }
    }
}
