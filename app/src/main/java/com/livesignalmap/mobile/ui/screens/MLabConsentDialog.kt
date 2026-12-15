package com.livesignalmap.mobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.ui.theme.SignalSpacing

@Composable
internal fun MLabConsentDialog(onDismiss: () -> Unit, onAccept: ((Boolean) -> Unit)? = null) {
    var rememberChoice by rememberSaveable { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.mlab_notice_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(SignalSpacing.Small)
            ) {
                Text(stringResource(R.string.mlab_notice_collection))
                Text(stringResource(R.string.mlab_notice_publication))
                Text(stringResource(R.string.mlab_notice_local))
                TextButton(onClick = { uriHandler.openUri("https://www.measurementlab.net/privacy/") },
                    modifier = Modifier.heightIn(min = SignalSpacing.TouchTarget)) {
                    Text(stringResource(R.string.mlab_privacy_link))
                }
                TextButton(onClick = { uriHandler.openUri("https://www.measurementlab.net/aup/") },
                    modifier = Modifier.heightIn(min = SignalSpacing.TouchTarget)) {
                    Text(stringResource(R.string.mlab_aup_link))
                }
                if (onAccept != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .heightIn(min = SignalSpacing.TouchTarget)
                            .toggleable(rememberChoice, role = Role.Checkbox) { rememberChoice = it },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(SignalSpacing.Small)
                    ) {
                        Checkbox(checked = rememberChoice, onCheckedChange = null)
                        Text(stringResource(R.string.mlab_remember_choice))
                    }
                }
            }
        },
        confirmButton = {
            if (onAccept == null) {
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = SignalSpacing.TouchTarget)) {
                    Text(stringResource(R.string.mlab_close))
                }
            } else {
                TextButton(onClick = { onAccept(rememberChoice) }, modifier = Modifier.heightIn(min = SignalSpacing.TouchTarget)) {
                    Text(stringResource(R.string.mlab_accept_and_start))
                }
            }
        },
        dismissButton = if (onAccept != null) {
            {
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = SignalSpacing.TouchTarget)) {
                    Text(stringResource(R.string.mlab_cancel))
                }
            }
        } else null
    )
}
