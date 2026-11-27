package com.kpcc.signage.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.kpcc.signage.core.i
import com.kpcc.signage.core.s
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.UUID

class UploadRow(val id: String, val name: String, val size: Long) {
    var progress by mutableStateOf(0f)
    var state by mutableStateOf("queued")  // queued, uploading, done, error
    var error by mutableStateOf<String?>(null)
    var kind by mutableStateOf<String?>(null)
}

/**
 * Upload queue owned by the session, not by a screen: rotating, folding or leaving the page never
 * cancels a running upload. Files go one at a time (keeps the signage PC calm), like the web admin.
 * Images and videos can go straight into a playlist; a new playlist is only created once the first
 * file has uploaded, so cancelling never leaves an empty playlist behind.
 */
class UploadQueue(private val session: Session, private val context: Context) {
    val rows = mutableStateListOf<UploadRow>()
    var target by mutableStateOf("")        // "" none | "new" | playlist id
    var newName by mutableStateOf("")
    var category by mutableStateOf("")
    var createdId by mutableStateOf<Int?>(null)
    var added by mutableStateOf<Triple<Int, String, Int>?>(null)  // playlist id, name, count
    var changed by mutableStateOf(0)
    private var job: Job? = null
    private val pending = ArrayDeque<Pair<UploadRow, Uri>>()

    val busy get() = rows.any { it.state == "uploading" || it.state == "queued" }

    fun reset() { if (!busy) { rows.clear(); createdId = null; added = null; target = ""; newName = "" } }

    fun enqueue(uris: List<Uri>) {
        for (u in uris) {
            val (name, size) = meta(u)
            val r = UploadRow(UUID.randomUUID().toString(), name, size)
            rows += r; pending += r to u
        }
        if (job?.isActive != true) job = session.scope.launch { drain() }
    }

    private suspend fun drain() {
        while (pending.isNotEmpty()) {
            val (r, u) = pending.removeFirst()
            r.state = "uploading"
            var tmp: java.io.File? = null
            try {
                var len = r.size
                var src: () -> java.io.InputStream = { context.contentResolver.openInputStream(u) ?: error("Cannot read ${r.name}") }
                if (len < 0) {  // provider does not report a size: stage a copy so the upload has a Content-Length
                    val f = java.io.File.createTempFile("upload", null, context.cacheDir).also { tmp = it }
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { src().use { i -> f.outputStream().use { i.copyTo(it) } } }
                    len = f.length(); src = { f.inputStream() }
                }
                val m = session.api.upload(r.name, category.ifBlank { null }, src, len) { p -> r.progress = p }
                r.kind = m.s("kind"); r.state = "done"; r.progress = 1f; changed++
                addToPlaylist(m.i("id"), m.s("kind"))
            } catch (e: Exception) { r.state = "error"; r.error = e.message ?: "Upload failed" }
            finally { tmp?.delete() }
        }
    }

    private suspend fun addToPlaylist(mediaId: Int, kind: String) {
        if (target.isEmpty() || (kind != "image" && kind != "video")) return
        try {
            var pid = if (target == "new") createdId else target.toIntOrNull()
            if (pid == null) { pid = session.admin.createPlaylist(newName.trim().ifEmpty { "New playlist" }).i("id"); createdId = pid }
            val p = session.admin.appendToPlaylist(pid, listOf(mediaId))
            added = Triple(pid, p.s("name"), (added?.takeIf { it.first == pid }?.third ?: 0) + p.i("added"))
        } catch (e: Exception) {
            rows.lastOrNull()?.error = "Uploaded, but not added to the playlist: ${e.message}"
        }
    }

    private fun meta(u: Uri): Pair<String, Long> {
        var name = u.lastPathSegment?.substringAfterLast('/') ?: "upload"
        var size = -1L
        runCatching {
            context.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { name = it }
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        }
        if (size < 0) size = runCatching { context.contentResolver.openAssetFileDescriptor(u, "r")?.use { it.length } }.getOrNull() ?: -1L
        return name to size
    }
}
