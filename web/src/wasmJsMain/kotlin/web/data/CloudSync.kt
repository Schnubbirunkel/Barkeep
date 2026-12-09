package de.schnubbirunkel.barkeep.data

import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Google Drive sync is Android only; the web version keeps its data in the browser. Same API as app/…/data/CloudSync.kt. */
class CloudSync(@Suppress("UNUSED_PARAMETER") context: Any?, @Suppress("UNUSED_PARAMETER") store: UserStore, @Suppress("UNUSED_PARAMETER") metaFile: String = "") {
    private val _state = MutableStateFlow(CloudState())
    val state: StateFlow<CloudState> = _state.asStateFlow()
    fun syncNow() {}
    fun onForeground() {}
    fun onBackground() {}
    fun signOut() {}
}

@Composable
fun rememberCloudSignIn(@Suppress("UNUSED_PARAMETER") cloud: CloudSync): () -> Unit = {}
