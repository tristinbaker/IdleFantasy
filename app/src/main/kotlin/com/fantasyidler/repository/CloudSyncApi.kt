package com.fantasyidler.repository

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject

/**
 * Client for the cloud save sync server (sync-server/ in this repo): the official one, or one a
 * player runs themselves. Blocking calls, so callers run them on an IO dispatcher. The sync key
 * is the only credential and goes as a bearer token. Open so tests can stand in a fake server.
 */
open class CloudSyncApi @Inject constructor() {

    data class RemoteMeta(val revision: Long, val updatedAt: Long, val device: String)

    class RemoteSave(val meta: RemoteMeta, val data: ByteArray)

    sealed interface UploadResult {
        data class Stored(val revision: Long, val updatedAt: Long) : UploadResult
        /** Another device uploaded first; [current] is what the server holds now. */
        data class Conflict(val current: RemoteMeta) : UploadResult
    }

    data class PairCode(val code: String, val expiresAt: Long)

    /** A non-success status; 401 means the key is unknown (sync was deleted from the server). */
    class HttpException(val status: Int) : IOException("HTTP $status")

    private val json = Json { ignoreUnknownKeys = true }

    /** True when an Idle Fantasy sync server answers at [server]. */
    open fun health(server: String): Boolean =
        try { request(server, "GET", "/v1/health").status == 200 } catch (_: IOException) { false }

    open fun createKey(server: String): String =
        parse(request(server, "POST", "/v1/keys").expect(201))["key"]!!.jsonPrimitive.content

    /** Null when the key exists but nothing has been uploaded yet. */
    open fun meta(server: String, key: String): RemoteMeta? {
        val r = request(server, "GET", "/v1/save/meta", key)
        if (r.status == 404) return null
        val o = parse(r.expect(200))
        return RemoteMeta(o["revision"]!!.jsonPrimitive.long, o["updated_at"]!!.jsonPrimitive.long, o["device"]!!.jsonPrimitive.content)
    }

    open fun download(server: String, key: String): RemoteSave? {
        val r = request(server, "GET", "/v1/save", key)
        if (r.status == 404) return null
        r.expect(200)
        val meta = RemoteMeta(
            revision  = r.headers["X-Revision"]?.toLongOrNull() ?: throw IOException("missing revision"),
            updatedAt = r.headers["X-Updated-At"]?.toLongOrNull() ?: 0L,
            device    = r.headers["X-Device"].orEmpty(),
        )
        return RemoteSave(meta, r.body)
    }

    open fun upload(server: String, key: String, baseRevision: Long, device: String, data: ByteArray): UploadResult {
        val r = request(server, "PUT", "/v1/save", key, data, "application/gzip",
            mapOf("X-Base-Revision" to baseRevision.toString(), "X-Device" to headerSafe(device)))
        if (r.status == 409) {
            val o = parse(r.body)
            return UploadResult.Conflict(RemoteMeta(o["revision"]!!.jsonPrimitive.long, o["updated_at"]!!.jsonPrimitive.long, o["device"]!!.jsonPrimitive.content))
        }
        val o = parse(r.expect(200))
        return UploadResult.Stored(o["revision"]!!.jsonPrimitive.long, o["updated_at"]!!.jsonPrimitive.long)
    }

    open fun delete(server: String, key: String) {
        request(server, "DELETE", "/v1/save", key).expect(204)
    }

    open fun createPairCode(server: String, key: String): PairCode {
        val o = parse(request(server, "POST", "/v1/pair", key).expect(201))
        return PairCode(o["code"]!!.jsonPrimitive.content, o["expires_at"]!!.jsonPrimitive.long)
    }

    /** The key behind a pairing code, or null when the code is wrong, used or expired. */
    open fun claimPairCode(server: String, code: String): String? {
        val body = buildJsonObject { put("code", code) }.toString().toByteArray()
        val r = request(server, "POST", "/v1/pair/claim", body = body, contentType = "application/json")
        if (r.status == 404) return null
        return parse(r.expect(200))["key"]!!.jsonPrimitive.content
    }

    private class Response(val status: Int, val body: ByteArray, val headers: Map<String, String>) {
        fun expect(code: Int): ByteArray = if (status == code) body else throw HttpException(status)
    }

    private fun parse(body: ByteArray): JsonObject = json.parseToJsonElement(body.decodeToString()).jsonObject

    private fun request(
        server: String,
        method: String,
        path: String,
        key: String? = null,
        body: ByteArray? = null,
        contentType: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): Response {
        val conn = URL(server.trimEnd('/') + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            conn.useCaches = false
            if (key != null) conn.setRequestProperty("Authorization", "Bearer $key")
            for ((name, value) in headers) conn.setRequestProperty(name, value)
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", contentType ?: "application/octet-stream")
                conn.setFixedLengthStreamingMode(body.size)
                conn.outputStream.use { it.write(body) }
            }
            val status = conn.responseCode
            val stream = if (status >= 400) conn.errorStream else conn.inputStream
            val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
            val names = listOf("X-Revision", "X-Updated-At", "X-Device")
            return Response(status, bytes, names.mapNotNull { n -> conn.getHeaderField(n)?.let { n to it } }.toMap())
        } finally {
            conn.disconnect()
        }
    }

    /** HTTP header values must stay printable ASCII. */
    private fun headerSafe(s: String): String = s.filter { it in ' '..'~' }.take(64).ifBlank { "Device" }

    companion object {
        const val OFFICIAL_SERVER = "https://idlefantasy-sync.tristinbaker.xyz"
    }
}
