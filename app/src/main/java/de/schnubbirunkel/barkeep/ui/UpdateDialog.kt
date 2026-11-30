package de.schnubbirunkel.barkeep.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.schnubbirunkel.barkeep.BuildConfig
import de.schnubbirunkel.barkeep.R
import de.schnubbirunkel.barkeep.data.Updater
import kotlinx.coroutines.launch

/** Shows "update available" with release notes; downloads and installs on request. */
@Composable
fun UpdateDialog(vm: AppViewModel) {
    val state by vm.update.collectAsState()
    val user by vm.user.collectAsState()
    val s = state as? UpdateState.Available ?: return
    if (!s.manual && s.release.version == user.settings.skippedVersion) return
    val lang = appLang()
    val installer = rememberUpdateInstaller()
    val openUrl = rememberOpenUrl()
    val scope = rememberCoroutineScope()
    var progress by remember(s) { mutableStateOf<Float?>(null) }
    var message by remember(s) { mutableStateOf<String?>(null) }
    val needsPermission = stringResource(R.string.update_permission)
    val failed = stringResource(R.string.update_failed, "%s")

    AlertDialog(
        onDismissRequest = { if (progress == null) vm.dismissUpdate() },
        title = { Text(stringResource(R.string.update_available_title)) },
        text = {
            Column {
                Text(stringResource(R.string.update_available_text, s.release.version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                    Text(Updater.notesFor(s.release.notes, lang), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.update_data_safe), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                progress?.let {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.update_downloading, (it * 100).toInt()), style = MaterialTheme.typography.labelSmall)
                }
                message?.let { Spacer(Modifier.height(8.dp)); Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }
            }
        },
        confirmButton = {
            Button(enabled = progress == null || message != null, onClick = {
                val url = s.release.apkUrl ?: return@Button
                message = null
                progress = 0f
                scope.launch {
                    try {
                        installer.install(url, s.release.apkSize) { p -> progress = p }
                        progress = null
                    } catch (e: NeedsInstallPermission) {
                        message = needsPermission
                    } catch (e: Exception) {
                        message = failed.replace("%s", e.message ?: "?")
                        progress = null
                    }
                }
            }) { Text(stringResource(R.string.update_install)) }
        },
        dismissButton = {
            Column {
                TextButton(enabled = progress == null || message != null, onClick = { vm.dismissUpdate() }) { Text(stringResource(R.string.update_later)) }
                if (!s.manual) TextButton(enabled = progress == null, onClick = { vm.skipUpdate(s.release.version) }) { Text(stringResource(R.string.update_skip)) }
                TextButton(onClick = { openUrl(s.release.pageUrl) }) { Text(stringResource(R.string.update_open_page)) }
            }
        },
    )
}
