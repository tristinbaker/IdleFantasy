package com.fantasyidler.repository

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.fantasyidler.data.model.CloudSyncState
import com.fantasyidler.data.model.PlayerExport
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.Skills
import com.fantasyidler.data.model.SyncBundle
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Optional cloud save sync: every save slot, shared through the sync server between the
 * Android app, the PC builds and the browser version. Off until the player turns it on.
 *
 * The app syncs when it comes to the foreground, every few minutes while it is open, and when
 * it goes to the background. A device whose last upload went through takes the cloud's saves
 * without asking (changes made by background alarms since then don't count as play); one that
 * was played but couldn't upload asks the player which saves to keep ([conflict]).
 */
@Singleton
class CloudSyncRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: CloudSyncApi,
    private val saveSlots: SaveSlotRepository,
    private val globalState: GlobalStateRepository,
    private val json: Json,
) {
    enum class Trigger { FOREGROUND, PERIODIC, BACKGROUND, MANUAL }

    enum class Action { NOTHING, PUSH, PULL, CONFLICT }

    data class SlotSummary(val slot: Int, val name: String, val totalLevel: Int, val coins: Long, val active: Boolean)

    data class SyncSide(val device: String, val playedAt: Long, val slots: List<SlotSummary>)

    /** Both sides have progress the other lacks; the player picks one. */
    data class Conflict(val cloud: SyncSide, val local: SyncSide)

    sealed interface Event {
        data class Downloaded(val device: String, val playedAt: Long) : Event
        /** The key stopped existing on the server (deleted from another device). */
        data object Unlinked : Event
    }

    enum class LinkResult { LINKED, INVALID_CODE, OFFLINE }

    enum class ServerResult { SAVED, NOT_HTTPS, UNREACHABLE, SYNC_ON }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private val _state = MutableStateFlow(CloudSyncState())
    val state: StateFlow<CloudSyncState> = _state

    private val _conflict = MutableStateFlow<Conflict?>(null)
    val conflict: StateFlow<Conflict?> = _conflict
    private var conflictRemote: CloudSyncApi.RemoteSave? = null

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _events = MutableSharedFlow<Event>(extraBufferCapacity = 4)
    val events: SharedFlow<Event> = _events

    init {
        scope.launch { _state.value = load() }
    }

    // ------------------------------------------------------------------ lifecycle triggers

    /** The app came to the foreground: catch up with the cloud, then count this as play. */
    fun onForeground() {
        scope.launch {
            sync(Trigger.FOREGROUND)
            mutex.withLock { if (load().enabled) save(load().copy(unpushed = true)) }
        }
    }

    fun onPeriodic() {
        scope.launch { sync(Trigger.PERIODIC) }
    }

    fun onBackground() {
        scope.launch { sync(Trigger.BACKGROUND) }
    }

    /** Uploads now and waits: for a desktop quit, where the process ends right after. */
    suspend fun flush(): Boolean = sync(Trigger.BACKGROUND)

    // ------------------------------------------------------------------ settings actions

    suspend fun syncNow(): Boolean = sync(Trigger.MANUAL)

    /** Starts syncing with a new key; this device's saves become the cloud copy. False when offline. */
    suspend fun turnOn(): Boolean = withContext(Dispatchers.IO) {
        val server = load().server
        val key = try { api.createKey(serverUrl(server)) } catch (_: IOException) { return@withContext false }
        mutex.withLock { save(CloudSyncState(key = key, unpushed = true, server = server)) }
        sync(Trigger.MANUAL)
        true
    }

    /**
     * Links to an existing sync through a pairing code (XXXX-YYYY) or the full recovery key.
     * A device with no progress takes the cloud's saves; one with progress asks first.
     */
    suspend fun link(input: String): LinkResult = withContext(Dispatchers.IO) {
        val code = input.uppercase().filter { it.isLetterOrDigit() }
        val server = load().server
        val key = try {
            when (code.length) {
                PAIR_CODE_LENGTH -> api.claimPairCode(serverUrl(server), code)
                KEY_LENGTH       -> try {
                    api.meta(serverUrl(server), code)
                    code
                } catch (e: CloudSyncApi.HttpException) {
                    if (e.status == 401) null else throw e
                }
                else             -> null
            }
        } catch (_: IOException) {
            return@withContext LinkResult.OFFLINE
        } ?: return@withContext LinkResult.INVALID_CODE
        val played = !saveSlots.isFreshDevice()
        mutex.withLock { save(CloudSyncState(key = key, unpushed = played, server = server)) }
        sync(Trigger.MANUAL)
        LinkResult.LINKED
    }

    suspend fun createPairCode(): CloudSyncApi.PairCode? = withContext(Dispatchers.IO) {
        val st = load()
        if (!st.enabled) return@withContext null
        try { api.createPairCode(serverUrl(st.server), st.key) } catch (_: IOException) { null }
    }

    /** Stops syncing here; with [deleteFromServer] the cloud copy goes too, unlinking every device. */
    suspend fun turnOff(deleteFromServer: Boolean): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val st = load()
            if (deleteFromServer && st.enabled) {
                try { api.delete(serverUrl(st.server), st.key) } catch (e: CloudSyncApi.HttpException) {
                    if (e.status != 401) return@withLock false
                } catch (_: IOException) { return@withLock false }
            }
            clearConflict()
            save(CloudSyncState(server = st.server))
            true
        }
    }

    /**
     * Points this device at [url], a sync server the player runs (blank: the official one).
     * Only while sync is off, since another server is another sync; it must answer over HTTPS.
     */
    suspend fun setServer(url: String): ServerResult = withContext(Dispatchers.IO) {
        val cleaned = url.trim().trimEnd('/')
        if (cleaned.isNotEmpty() && (!cleaned.startsWith("https://", ignoreCase = true) || cleaned.length <= "https://".length)) {
            return@withContext ServerResult.NOT_HTTPS
        }
        if (cleaned.isNotEmpty() && !api.health(cleaned)) return@withContext ServerResult.UNREACHABLE
        mutex.withLock {
            val st = load()
            if (st.enabled) return@withLock ServerResult.SYNC_ON
            save(st.copy(server = cleaned))
            ServerResult.SAVED
        }
    }

    suspend fun hasBackup(): Boolean = saveSlots.hasSyncBackup()

    /** Puts back the saves from before the last cloud download; the next sync uploads them. */
    suspend fun undoLastDownload(): Boolean = withContext(Dispatchers.IO) {
        val restored = mutex.withLock {
            // Mid-collect the undo is refused; the backup stays for another try.
            try { saveSlots.restoreSyncBackup() } catch (_: CollectInProgressException) { false }
                .also { if (it && load().enabled) save(load().copy(unpushed = true)) }
        }
        if (restored) sync(Trigger.MANUAL)
        restored
    }

    /** The player's answer to [conflict]: the cloud's saves, or this device's. */
    suspend fun resolveConflict(keepCloud: Boolean) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val st = load()
            val remote = conflictRemote ?: return@withLock
            clearConflict()
            try {
                if (keepCloud) applyRemote(st, remote)
                else {
                    saveSlots.writeSyncBackup(decode(remote.data))
                    val bundle = saveSlots.exportBundle()
                    push(st, bundle, hashOf(bundle), remote.meta.revision, Trigger.MANUAL)
                }
            } catch (e: IOException) {
                fail(st, e)
            } catch (_: CollectInProgressException) {
                // Nothing was loaded: keep the choice open until the collect finishes.
                raiseConflict(st, saveSlots.exportBundle(), remote)
            }
        }
    }

    // ------------------------------------------------------------------ the sync itself

    internal suspend fun sync(trigger: Trigger): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val st = load()
            if (!st.enabled || _conflict.value != null) return@withLock false
            _busy.value = true
            try {
                val remote = api.meta(serverUrl(st.server), st.key)
                val bundle = saveSlots.exportBundle()
                val hash = hashOf(bundle)
                when (decide(st, remote?.revision, hash)) {
                    Action.NOTHING  -> save(st.copy(
                        lastSyncAt = System.currentTimeMillis(), lastError = "",
                        unpushed   = st.unpushed && trigger != Trigger.BACKGROUND,
                    ))
                    Action.PUSH     -> {
                        // A wiped save here must never silently replace real progress in the cloud.
                        val cloud = if (remote != null && saveSlots.isFreshDevice()) api.download(serverUrl(st.server), st.key) else null
                        if (cloud != null && hasProgress(decode(cloud.data))) raiseConflict(st, bundle, cloud)
                        else push(st, bundle, hash, remote?.revision ?: 0L, trigger)
                    }
                    Action.PULL     -> pull(st, bundle, hash, trigger)
                    Action.CONFLICT -> conflictOrReplace(st, bundle, hash, api.download(serverUrl(st.server), st.key) ?: return@withLock false, trigger)
                }
                true
            } catch (e: IOException) {
                fail(st, e)
                false
            } catch (_: CollectInProgressException) {
                // A download waits for the collect to finish; the next sync applies it.
                false
            } finally {
                _busy.value = false
            }
        }
    }

    private suspend fun push(st: CloudSyncState, bundle: SyncBundle, hash: String, base: Long, trigger: Trigger) {
        when (val result = api.upload(serverUrl(st.server), st.key, base, deviceName(), encode(bundle))) {
            is CloudSyncApi.UploadResult.Stored -> save(st.copy(
                revision   = result.revision,
                hash       = hash,
                unpushed   = trigger != Trigger.BACKGROUND,
                lastSyncAt = System.currentTimeMillis(),
                lastError  = "",
            ))
            // Another device uploaded since the check: decide again against what it stored.
            is CloudSyncApi.UploadResult.Conflict ->
                if (st.unpushed && hash != st.hash) conflictOrReplace(st, bundle, hash, api.download(serverUrl(st.server), st.key) ?: return, trigger)
                else pull(st, bundle, hash, trigger)
        }
    }

    private suspend fun pull(st: CloudSyncState, bundle: SyncBundle, hash: String, trigger: Trigger) {
        val remote = api.download(serverUrl(st.server), st.key) ?: return
        val cloud = decodeOrNull(remote.data) ?: return replaceUnreadable(st, bundle, hash, remote, trigger)
        applyRemote(st, remote, cloud)
    }

    private suspend fun conflictOrReplace(st: CloudSyncState, bundle: SyncBundle, hash: String, remote: CloudSyncApi.RemoteSave, trigger: Trigger) {
        if (decodeOrNull(remote.data) == null) replaceUnreadable(st, bundle, hash, remote, trigger)
        else raiseConflict(st, bundle, remote)
    }

    /**
     * A cloud copy that won't decode (an upload cut off before the server checked) holds nothing
     * to keep, so saves with progress go up over it. A wiped device leaves it alone: picked apart
     * by hand, it is still the only copy of someone's progress.
     */
    private suspend fun replaceUnreadable(st: CloudSyncState, bundle: SyncBundle, hash: String, remote: CloudSyncApi.RemoteSave, trigger: Trigger) {
        if (saveSlots.isFreshDevice()) throw UnreadableBundleException(null)
        push(st, bundle, hash, remote.meta.revision, trigger)
    }

    private suspend fun applyRemote(st: CloudSyncState, remote: CloudSyncApi.RemoteSave, cloud: SyncBundle = decode(remote.data)) {
        saveSlots.applyBundle(cloud)
        // Hash what the import left behind, which is what the next check exports.
        val applied = hashOf(saveSlots.exportBundle())
        save(st.copy(
            revision   = remote.meta.revision,
            hash       = applied,
            unpushed   = false,
            lastSyncAt = System.currentTimeMillis(),
            lastError  = "",
        ))
        _events.tryEmit(Event.Downloaded(remote.meta.device, remote.meta.updatedAt))
    }

    private suspend fun raiseConflict(st: CloudSyncState, local: SyncBundle, remote: CloudSyncApi.RemoteSave) {
        val cloud = decode(remote.data)
        conflictRemote = remote
        _conflict.value = Conflict(
            cloud = SyncSide(remote.meta.device, remote.meta.updatedAt, summaries(cloud)),
            local = SyncSide(deviceName(), System.currentTimeMillis(), summaries(local)),
        )
        save(st.copy(lastError = ""))
    }

    private fun clearConflict() {
        conflictRemote = null
        _conflict.value = null
    }

    private suspend fun fail(st: CloudSyncState, e: IOException) {
        if (e is CloudSyncApi.HttpException && e.status == 401) {
            clearConflict()
            save(CloudSyncState(server = st.server))
            _events.tryEmit(Event.Unlinked)
        } else {
            save(st.copy(lastError = when (e) {
                is CloudSyncApi.HttpException -> ERROR_SERVER
                is UnreadableBundleException  -> ERROR_CORRUPT
                else                          -> ERROR_OFFLINE
            }))
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun serverUrl(server: String): String = server.ifBlank { CloudSyncApi.OFFICIAL_SERVER }

    private suspend fun load(): CloudSyncState {
        val raw = globalState.getCloudSyncState() ?: return CloudSyncState()
        return try { json.decodeFromString(CloudSyncState.serializer(), raw) } catch (_: Exception) { CloudSyncState() }
    }

    private suspend fun save(st: CloudSyncState) {
        globalState.setCloudSyncState(json.encodeToString(CloudSyncState.serializer(), st))
        _state.value = st
    }

    private fun encode(bundle: SyncBundle): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(json.encodeToString(SyncBundle.serializer(), bundle).toByteArray()) }
        return out.toByteArray()
    }

    private fun decode(data: ByteArray): SyncBundle =
        try {
            json.decodeFromString(SyncBundle.serializer(), GZIPInputStream(ByteArrayInputStream(data)).use { it.readBytes() }.decodeToString())
        } catch (e: Exception) {
            throw UnreadableBundleException(e)
        }

    private fun decodeOrNull(data: ByteArray): SyncBundle? =
        try { decode(data) } catch (_: UnreadableBundleException) { null }

    /** Content hash ignoring each slot's export timestamp, which changes on every export. */
    internal fun hashOf(bundle: SyncBundle): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("active=${bundle.activeSlot}".toByteArray())
        for ((slot, text) in bundle.slots.toSortedMap()) {
            val content = try {
                JsonObject(json.parseToJsonElement(text).jsonObject - "exported_at").toString()
            } catch (_: Exception) {
                text
            }
            digest.update("|$slot|".toByteArray())
            digest.update(content.toByteArray())
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Any slot with XP or coins. */
    private fun hasProgress(bundle: SyncBundle): Boolean = bundle.slots.values.any { text ->
        try {
            val export: PlayerExport = json.decodeFromString(text)
            export.coins > 0L || json.decodeFromString<Map<String, Long>>(export.skillXp).values.any { it > 0L }
        } catch (_: Exception) {
            true
        }
    }

    private fun summaries(bundle: SyncBundle): List<SlotSummary> = (1..SaveSlotRepository.MAX_SLOTS).mapNotNull { slot ->
        val text = bundle.slots[slot] ?: return@mapNotNull null
        try {
            val export: PlayerExport = json.decodeFromString(text)
            val flags: PlayerFlags = json.decodeFromString(export.flags)
            val levels: Map<String, Int> = json.decodeFromString(export.skillLevels)
            SlotSummary(slot, flags.characterName, levels.filterKeys { it in Skills.ALL }.values.sum(), export.coins, slot == bundle.activeSlot)
        } catch (_: Exception) {
            null
        }
    }

    private fun deviceName(): String =
        (try { Settings.Global.getString(context.contentResolver, "device_name") } catch (_: Exception) { null })
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL ?: "Device"

    /** The cloud copy isn't a readable save, as opposed to the server being out of reach. */
    class UnreadableBundleException(cause: Throwable?) : IOException("unreadable bundle", cause)

    companion object {
        const val PERIODIC_MS = 5 * 60_000L
        const val PAIR_CODE_LENGTH = 8
        const val KEY_LENGTH = 20
        const val ERROR_OFFLINE = "offline"
        const val ERROR_SERVER = "server"
        const val ERROR_CORRUPT = "corrupt"

        /** Errors that won't clear by reconnecting, worth a badge outside Settings. */
        fun needsAttention(state: CloudSyncState): Boolean =
            state.enabled && state.lastError in setOf(ERROR_SERVER, ERROR_CORRUPT)

        /**
         * What a sync does, given this device's link, the server's revision (null: nothing
         * uploaded yet) and the hash of the saves here now. Real play since the last upload
         * plus a newer cloud copy is the one case that needs the player.
         */
        internal fun decide(state: CloudSyncState, remoteRevision: Long?, localHash: String): Action = when {
            remoteRevision == null                       -> Action.PUSH
            remoteRevision == state.revision             -> if (localHash != state.hash) Action.PUSH else Action.NOTHING
            state.unpushed && localHash != state.hash    -> Action.CONFLICT
            else                                         -> Action.PULL
        }
    }
}
