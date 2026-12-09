package de.schnubbirunkel.barkeep.data

/**
 * State of the optional Google Drive sync (shared; the sync itself is Android code in CloudSync.kt,
 * the web build has a stub that is never connected).
 */
data class CloudState(
    /** Google account the data is synced with, null = not connected. */
    val account: String? = null,
    val syncing: Boolean = false,
    /** Last successful sync (epoch millis), 0 = never. */
    val lastSync: Long = 0L,
    /** Message of the last failed sync, null = fine. */
    val error: String? = null,
    /** Google wants the user to confirm access again (token revoked or expired consent). */
    val needsSignIn: Boolean = false,
)
