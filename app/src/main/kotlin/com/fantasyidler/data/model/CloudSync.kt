package com.fantasyidler.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What cloud save sync uploads: every save slot, as save-file JSON, and which one is live. */
@Serializable
data class SyncBundle(
    @SerialName("v") val version: Int = 1,
    @SerialName("active_slot") val activeSlot: Int,
    /** Slot → full save export (the save-slot file format). A missing slot is empty. */
    @SerialName("slots") val slots: Map<Int, String>,
)

/** This device's sync link. Kept in GlobalState, so it never travels inside a save. */
@Serializable
data class CloudSyncState(
    @SerialName("key") val key: String = "",
    /** Server revision this device last uploaded or downloaded. */
    @SerialName("revision") val revision: Long = 0L,
    /** Content hash of the bundle at that revision, to tell real local changes apart. */
    @SerialName("hash") val hash: String = "",
    /** Played here since the last upload went through. */
    @SerialName("unpushed") val unpushed: Boolean = false,
    @SerialName("last_sync_at") val lastSyncAt: Long = 0L,
    /** Why the last attempt failed ("offline", "server"), empty when it worked. */
    @SerialName("last_error") val lastError: String = "",
    /** A server the player runs themselves (https URL); empty means the official one. */
    @SerialName("server") val server: String = "",
) {
    val enabled: Boolean get() = key.isNotEmpty()
}
