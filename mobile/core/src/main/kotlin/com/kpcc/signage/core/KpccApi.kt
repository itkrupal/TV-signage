package com.kpcc.signage.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.Source
import okio.buffer
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class ApiException(message: String, val status: Int, val data: JsonElement? = null) : IOException(message) {
    val mustChangePassword: Boolean get() = data.b("must_change")
}

/** Cookie jar kept in memory per API instance (the session cookie is HttpOnly, SameSite=Strict). */
class MemoryCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, Cookie>()
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        for (c in cookies) {
            val k = "${c.domain}|${c.path}|${c.name}"
            if (c.expiresAt < System.currentTimeMillis() || c.value.isEmpty()) store.remove(k) else store[k] = c
        }
    }
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        store.entries.removeIf { it.value.expiresAt < now }
        return store.values.filter { it.matches(url) }
    }
    fun header(url: HttpUrl): String = loadForRequest(url).joinToString("; ") { "${it.name}=${it.value}" }
    fun clear() = store.clear()
}

data class SseEvent(val event: String, val data: JsonElement)

/**
 * Talks to one KPCC Signage server (`http://host:port`). Same REST API as the web admin:
 * JSON bodies, cookie session, and an `Origin` header that matches the server on writes.
 */
class KpccApi(baseUrl: String, base: OkHttpClient = sharedClient) {
    val base: HttpUrl = baseUrl.trimEnd('/').toHttpUrl()
    val cookies = MemoryCookieJar()
    val client: OkHttpClient = base.newBuilder().cookieJar(cookies).build()
    private val streamClient: OkHttpClient = client.newBuilder().readTimeout(0, TimeUnit.SECONDS).build()

    /** `scheme://host[:port]`, exactly what the server compares with its Host header. */
    val origin: String = buildString {
        append(this@KpccApi.base.scheme).append("://").append(this@KpccApi.base.host)
        if (this@KpccApi.base.port != HttpUrl.defaultPort(this@KpccApi.base.scheme)) append(':').append(this@KpccApi.base.port)
    }

    fun url(path: String): HttpUrl = if (path.startsWith("http://") || path.startsWith("https://")) path.toHttpUrl()
        else (origin + (if (path.startsWith("/")) path else "/$path")).toHttpUrl()

    fun cookieHeader(): String = cookies.header(base)

    suspend fun get(path: String): JsonElement = send("GET", path, null)
    suspend fun post(path: String, body: Any? = emptyMap<String, Any>()): JsonElement = send("POST", path, body)
    suspend fun put(path: String, body: Any?): JsonElement = send("PUT", path, body)
    suspend fun patch(path: String, body: Any?): JsonElement = send("PATCH", path, body)
    suspend fun delete(path: String): JsonElement = send("DELETE", path, null)

    suspend fun send(method: String, path: String, body: Any?): JsonElement {
        val rb: RequestBody? = when {
            body != null -> KJson.encodeToString(JsonElement.serializer(), jsonOf(body)).toRequestBody(JSON)
            method == "POST" || method == "PUT" || method == "PATCH" -> "{}".toRequestBody(JSON)
            else -> null
        }
        val req = Request.Builder().url(url(path)).method(method, rb).apply {
            header("Accept", "application/json")
            if (method != "GET") header("Origin", origin)
        }.build()
        return execute(client.newCall(req))
    }

    /** Streams [length] bytes from [input] to `PUT /api/media/upload`, reporting progress 0..1. */
    suspend fun upload(filename: String, category: String?, input: () -> InputStream, length: Long,
                       onProgress: (Float) -> Unit = {}): JsonElement {
        val u = url("/api/media/upload").newBuilder().addQueryParameter("filename", filename).apply {
            if (!category.isNullOrBlank()) addQueryParameter("category", category)
        }.build()
        val body = object : RequestBody() {
            override fun contentType() = OCTET
            override fun contentLength() = length
            override fun writeTo(sink: BufferedSink) {
                input().use { ins ->
                    val buf = ByteArray(64 * 1024)
                    var sent = 0L
                    var last = -1
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        sink.write(buf, 0, n)
                        sent += n
                        val pct = if (length > 0) (sent * 100 / length).toInt() else 0
                        if (pct != last) { last = pct; onProgress(pct / 100f) }
                    }
                }
            }
        }
        val req = Request.Builder().url(u).put(body).header("Origin", origin).build()
        val slow = client.newBuilder().writeTimeout(30, TimeUnit.MINUTES).readTimeout(10, TimeUnit.MINUTES).build()
        return execute(slow.newCall(req))
    }

    /** Raw bytes (e.g. kpcc.log, backup download). */
    suspend fun download(path: String, sink: (okio.BufferedSource) -> Unit) = withContext(Dispatchers.IO) {
        val call = client.newCall(Request.Builder().url(url(path)).build())
        val resp = call.await()
        resp.use {
            if (!it.isSuccessful) throw ApiException("Download failed (${it.code})", it.code)
            sink(it.body!!.source())
        }
    }

    /**
     * Server-sent events from `/api/admin/events` (player, metrics, log, manifest, displays, net…).
     * Completes when the connection drops; callers reconnect.
     */
    fun events(path: String = "/api/admin/events"): Flow<SseEvent> = callbackFlow {
        val call = streamClient.newCall(Request.Builder().url(url(path)).header("Accept", "text/event-stream").build())
        val t = Thread {
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) throw ApiException("Event stream refused (${resp.code})", resp.code)
                    val src = resp.body!!.source()
                    var ev = "message"
                    val data = StringBuilder()
                    while (!src.exhausted()) {
                        val line = src.readUtf8Line() ?: break
                        when {
                            line.isEmpty() -> {
                                if (data.isNotEmpty()) {
                                    val el = runCatching { parseJson(data.toString()) }.getOrElse { JsonNull }
                                    trySend(SseEvent(ev, el))
                                }
                                ev = "message"; data.setLength(0)
                            }
                            line.startsWith(":") -> Unit
                            line.startsWith("event:") -> ev = line.substringAfter(':').trim()
                            line.startsWith("data:") -> { if (data.isNotEmpty()) data.append('\n'); data.append(line.substringAfter(':').removePrefix(" ")) }
                        }
                    }
                }
                close()
            } catch (e: Exception) {
                close(if (call.isCanceled()) null else e)
            }
        }.apply { isDaemon = true; name = "kpcc-sse" }
        t.start()
        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)

    /**
     * The body is read on the IO dispatcher, never on the caller's thread: screens call the API from the
     * main thread, and Android throws NetworkOnMainThreadException on any socket read there.
     */
    private suspend fun execute(call: Call): JsonElement = withContext(Dispatchers.IO) {
        val resp = call.await()
        resp.use { r ->
            val text = r.body?.string().orEmpty()
            val data = if (text.isBlank()) JsonNull else runCatching { parseJson(text) }.getOrElse { JsonNull }
            if (!r.isSuccessful) {
                val msg = data.s("error").ifBlank { "Request failed (${r.code})" }
                throw ApiException(msg, r.code, data)
            }
            data
        }
    }

    companion object {
        val JSON = "application/json".toMediaType()
        val OCTET = "application/octet-stream".toMediaType()
        val sharedClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()

        /** "192.168.1.8", "192.168.1.8:8099", "http://host:port/admin/" → normalized base URL. */
        fun normalize(input: String, defaultPort: Int = 8080): String {
            var s = input.trim()
            if (!s.contains("://")) s = "http://$s"
            val u = s.toHttpUrl()
            val explicitPort = Regex("^[a-z]+://[^/]+:(\\d+)").find(s) != null
            val port = if (explicitPort) u.port else defaultPort
            val host = if (u.host.contains(':')) "[${u.host}]" else u.host
            return "${u.scheme}://$host:$port"
        }
    }
}

suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(ApiException(friendly(e), 0))
        }
        override fun onResponse(call: Call, response: Response) = cont.resume(response)
    })
    cont.invokeOnCancellation { runCatching { cancel() } }
}

private fun friendly(e: IOException): String = when (e) {
    is java.net.SocketTimeoutException -> "The server did not answer in time"
    is java.net.ConnectException -> "Cannot reach the KPCC server"
    is java.net.UnknownHostException -> "Unknown host"
    else -> e.message ?: "Network error"
}

fun JsonElement?.asObject(): JsonObject = this.obj() ?: JsonObject(emptyMap())
