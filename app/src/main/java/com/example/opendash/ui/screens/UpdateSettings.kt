package com.example.opendash.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.opendash.BuildConfig
import com.example.opendash.ui.OpenDashIcons
import com.example.opendash.ui.components.BtnSize
import com.example.opendash.ui.components.OpenDashBtn
import com.example.opendash.util.AppUpdater
import com.example.opendash.util.UpdateState

/** "Check for update": looks at GitHub only when tapped, and installs only when confirmed. */
@Composable
fun UpdateSettings() {
    val ctx = LocalContext.current
    val state by AppUpdater.state.collectAsState()

    // The rider already tapped Update, so go straight on to Android's own install question.
    LaunchedEffect(state) {
        (state as? UpdateState.Ready)?.let { if (!it.opened) AppUpdater.install(ctx, it.file) }
    }

    val message = when (val s = state) {
        UpdateState.Idle -> "Installed: ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})"
        UpdateState.Checking -> "Checking…"
        UpdateState.UpToDate -> "You have the latest version, ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})."
        is UpdateState.Available ->
            "New version: ${s.release.title} (build ${s.release.build}), ${s.release.bytes / 1_000_000} MB"
        is UpdateState.Downloading -> "Downloading… ${s.percent}%"
        is UpdateState.Ready -> "Downloaded and checked. If Android asked for permission, allow it, come back and tap Install."
        is UpdateState.Failed -> s.message
    }
    Text(
        message,
        color = if (state is UpdateState.Failed) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 13.sp,
        modifier = Modifier.padding(bottom = 10.dp),
    )
    val busy = state is UpdateState.Checking || state is UpdateState.Downloading
    OpenDashBtn(
        when (state) {
            is UpdateState.Available -> "Update"
            is UpdateState.Ready -> "Install"
            else -> "Check for update"
        },
        onClick = {
            when (val s = state) {
                is UpdateState.Available -> AppUpdater.download(ctx, s.release)
                is UpdateState.Ready -> AppUpdater.install(ctx, s.file)
                else -> AppUpdater.check()
            }
        },
        icon = OpenDashIcons.Sync,
        size = BtnSize.Sm,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth(),
    )
}
