package com.fantasyidler.repository

import com.fantasyidler.data.db.dao.GlobalStateDao
import com.fantasyidler.data.model.GlobalState
import com.fantasyidler.data.model.GlobalStateKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Which notifications this device shows. Kept per device rather than per character, because
 * an inactive character's crops still finish and notify while another character is played.
 */
@Serializable
data class NotificationPrefs(
    /** True: notify after every finished session. False: only once that queue has nothing left running. */
    @SerialName("every_session") val everySession: Boolean = false,
    val skills: Boolean = true,
    val workers: Boolean = true,
    @SerialName("pet_arena") val petArena: Boolean = true,
    val farming: Boolean = true,
    val sieges: Boolean = true,
    val boosts: Boolean = true,
)

@Singleton
class NotificationPrefsRepository @Inject constructor(
    private val dao: GlobalStateDao,
    private val json: Json,
) {
    suspend fun get(): NotificationPrefs = dao.getValue(GlobalStateKey.NOTIFICATION_PREFS)
        ?.let { runCatching { json.decodeFromString(NotificationPrefs.serializer(), it) }.getOrNull() }
        ?: NotificationPrefs()

    suspend fun set(prefs: NotificationPrefs) {
        dao.setValue(GlobalState(
            key       = GlobalStateKey.NOTIFICATION_PREFS,
            value     = json.encodeToString(NotificationPrefs.serializer(), prefs),
            updatedAt = System.currentTimeMillis(),
        ))
    }
}
