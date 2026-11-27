package com.kpcc.signage.data

import android.content.Context
import coil.ImageLoader
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.kpcc.signage.core.Admin
import com.kpcc.signage.core.ApiException
import com.kpcc.signage.core.KpccApi
import com.kpcc.signage.core.SseEvent
import com.kpcc.signage.core.o
import com.kpcc.signage.core.s
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** One signed-in connection to a server: API, live events and an image loader sharing the session cookie. */
class Session(
    context: Context,
    val server: SavedServer,
    val api: KpccApi,
    initialUser: JsonObject,
    val systemName: String,
) {
    val admin = Admin(api)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _user = MutableStateFlow(initialUser)
    val user: StateFlow<JsonObject> = _user
    val username: String get() = _user.value.s("username")
    fun passwordChanged() { _user.value = JsonObject(_user.value + ("must_change" to kotlinx.serialization.json.JsonPrimitive(false))) }

    private val _events = MutableSharedFlow<SseEvent>(extraBufferCapacity = 64)
    /** player, metrics, log, manifest, displays, net — same events as the web admin's EventSource. */
    val events: SharedFlow<SseEvent> = _events

    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online

    /** Emits when the server says the session is gone (401) so the app can sign in again. */
    val signedOut = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    val images: ImageLoader = ImageLoader.Builder(context)
        .okHttpClient(api.client)
        .memoryCache { MemoryCache.Builder(context).maxSizePercent(0.2).build() }
        .diskCache { DiskCache.Builder().directory(context.cacheDir.resolve("thumbs")).maxSizeBytes(80L * 1024 * 1024).build() }
        .components { add(SvgDecoder.Factory()) }
        .crossfade(true)
        .build()

    private val appContext = context.applicationContext
    /** Upload queue that outlives screens and configuration changes. */
    val uploads by lazy { UploadQueue(this, appContext) }
    /** Selections and unsaved edits that must survive fold/unfold and page switches. */
    val memory = mutableMapOf<String, Any?>()

    fun abs(path: String?): String? = path?.let { if (it.startsWith("http")) it else api.origin + it }

    fun start() {
        scope.launch {
            var retry = 1000L
            while (isActive) {
                try {
                    api.events().collect { ev ->
                        if (ev.event == "hello") { retry = 1000; _online.value = true }
                        _events.emit(ev)
                    }
                } catch (e: ApiException) {
                    if (e.status == 401) { signedOut.tryEmit(Unit); return@launch }
                } catch (_: Exception) { }
                _online.value = false
                delay(retry)
                retry = (retry * 2).coerceAtMost(15000)
            }
        }
    }

    /** Runs an API call; a 401 anywhere means the cookie expired. */
    suspend fun <T> call(block: suspend Admin.() -> T): T = guard { admin.block() }
    suspend fun <T> guard(block: suspend () -> T): T = try { block() } catch (e: ApiException) {
        if (e.status == 401) signedOut.tryEmit(Unit)
        throw e
    }

    fun close() {
        scope.cancel()
        images.shutdown()
    }

    val mustChange: Boolean get() = _user.value["must_change"]?.toString() == "true"
    val serverVersion: String get() = server.version
    companion object {
        fun userOf(login: JsonObject): JsonObject = login.o("user")
    }
}
