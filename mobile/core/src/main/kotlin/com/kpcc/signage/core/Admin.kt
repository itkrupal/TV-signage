package com.kpcc.signage.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder

/**
 * Every admin call the app makes, one function per web-admin request (see app/static/admin/pages/).
 * Keeping them here (pure JVM) lets the integration tests exercise exactly what the screens send.
 */
class Admin(val api: KpccApi) {
    private fun q(vararg p: Pair<String, Any?>): String = p.filter { it.second != null && it.second.toString().isNotEmpty() }
        .joinToString("&") { "${it.first}=${URLEncoder.encode(it.second.toString(), "UTF-8")}" }.let { if (it.isEmpty()) "" else "?$it" }

    // ------------------------------------------------------------- auth
    suspend fun health() = api.get("/api/health").asObject()
    suspend fun discover() = api.get("/api/discover").asObject()
    suspend fun me() = api.get("/api/auth/me").asObject()
    suspend fun login(username: String, password: String, remember: Boolean = true) =
        api.post("/api/auth/login", obj("username" to username, "password" to password, "remember" to remember)).asObject()
    suspend fun logout() = api.post("/api/auth/logout")
    suspend fun changePassword(current: String, new: String) = api.post("/api/auth/password", obj("current" to current, "new" to new))

    // --------------------------------------------------------- overview
    suspend fun overview() = api.get("/api/overview").asObject()

    // ---------------------------------------------------------- screens
    suspend fun screens() = api.get("/api/screens").asObject()
    suspend fun screen(id: Int) = api.get("/api/screens/$id").asObject()
    suspend fun createScreen(name: String) = api.post("/api/screens", obj("name" to name, "settings" to obj("autostart" to false))).asObject()
    suspend fun saveScreen(id: Int, body: JsonObject) = api.put("/api/screens/$id", body).asObject()
    suspend fun deleteScreen(id: Int) = api.delete("/api/screens/$id")
    suspend fun screenStatus(id: Int) = api.get("/api/screens/$id/status").asObject()
    /** start, stop, restart, reload, next, previous, apply_now, identify */
    suspend fun player(id: Int, action: String) = api.post("/api/screens/$id/player/$action").asObject()
    suspend fun override(id: Int, playlistId: Int?, url: String?, muted: Boolean?, minutes: Int?) =
        api.post("/api/screens/$id/override",
            if (url != null) obj("url" to url, "muted" to muted, "minutes" to minutes) else obj("playlist_id" to playlistId, "minutes" to minutes)).asObject()
    suspend fun clearOverride(id: Int) = api.delete("/api/screens/$id/override")
    suspend fun playerNow(id: Int) = api.get("/api/player/$id/now").asObject()
    suspend fun manifest(id: Int, playlist: Int? = null) = api.get("/api/player/$id/manifest" + q("playlist" to playlist)).asObject()

    // ------------------------------------------------------------ media
    suspend fun media(search: String = "", kind: String = "", category: String = "", status: String = "", sort: String = "") =
        api.get("/api/media" + q("search" to search, "kind" to kind, "category" to category, "status" to status, "sort" to sort)).asObject()
    suspend fun mediaDetail(id: Int) = api.get("/api/media/$id").asObject()
    suspend fun updateMedia(id: Int, title: String, category: String, tags: List<String>) =
        api.patch("/api/media/$id", obj("title" to title, "category" to category, "tags" to tags)).asObject()
    suspend fun deleteMedia(id: Int) = api.delete("/api/media/$id?force=1")
    suspend fun deleteMediaMany(ids: Collection<Int>) = api.post("/api/media/delete", obj("ids" to ids.toList(), "force" to true)).asObject()
    suspend fun scan() = api.post("/api/media/scan").asObject()
    suspend fun browse(path: String) = api.get("/api/media/browse" + q("path" to path).ifEmpty { "?path=" }).asObject()
    suspend fun storage() = api.get("/api/storage").asObject()
    suspend fun changeStorage(root: String, migrate: Boolean) = api.put("/api/storage", obj("media_root" to root, "migrate" to migrate)).asObject()

    // -------------------------------------------------------- playlists
    suspend fun playlists() = api.get("/api/playlists").asObject()
    suspend fun playlist(id: Int) = api.get("/api/playlists/$id").asObject()
    suspend fun createPlaylist(name: String) = api.post("/api/playlists", obj("name" to name, "settings" to obj())).asObject()
    suspend fun savePlaylist(id: Int, body: JsonObject) = api.put("/api/playlists/$id", body).asObject()
    suspend fun deletePlaylist(id: Int) = api.delete("/api/playlists/$id")
    suspend fun appendToPlaylist(id: Int, mediaIds: List<Int>) = api.post("/api/playlists/$id/append", obj("media_ids" to mediaIds)).asObject()
    suspend fun duplicatePlaylist(id: Int) = api.post("/api/playlists/$id/duplicate").asObject()
    suspend fun setDefaultPlaylist(id: Int) = api.post("/api/playlists/$id/default").asObject()
    suspend fun designPreview(design: JsonObject) = api.post("/api/playlists/design-preview", obj("design" to design)).asObject()
    suspend fun streamCheck(url: String) = api.post("/api/stream/check", obj("url" to url)).asObject()

    /**
     * "Save & apply now": saves, then restarts the playlist on every screen that is playing it.
     * Returns the names of the screens that were restarted.
     */
    suspend fun savePlaylistAndApply(id: Int, body: JsonObject): List<String> {
        savePlaylist(id, body)
        val onAir = runCatching { screens().a("items").objects() }.getOrDefault(emptyList())
            .filter { it.o("playlist").int("id") == id }
        for (s in onAir) runCatching { player(s.o("screen").i("id"), "apply_now") }
        return onAir.map { it.o("screen").s("name") }
    }

    // ----------------------------------------------------------- clocks
    suspend fun clocks() = api.get("/api/clocks").asObject()
    suspend fun cities() = api.get("/api/clocks/cities").asObject()
    suspend fun board(id: Int) = api.get("/api/clocks/$id").asObject()
    suspend fun createBoard(name: String, cities: JsonArray) = api.post("/api/clocks", obj("name" to name, "cities" to cities)).asObject()
    suspend fun saveBoard(id: Int, name: String, cities: JsonArray, settings: JsonObject) =
        api.put("/api/clocks/$id", obj("name" to name, "cities" to cities, "settings" to settings)).asObject()
    suspend fun deleteBoard(id: Int) = api.delete("/api/clocks/$id")

    // -------------------------------------------------------- schedules
    suspend fun schedules() = api.get("/api/schedules").asObject()
    suspend fun createSchedule(body: JsonObject) = api.post("/api/schedules", body).asObject()
    suspend fun saveSchedule(id: Int, body: JsonObject) = api.put("/api/schedules/$id", body).asObject()
    suspend fun deleteSchedule(id: Int) = api.delete("/api/schedules/$id")

    // --------------------------------------------------------- displays
    suspend fun displays(refresh: Boolean = false) = api.get("/api/displays" + if (refresh) "?refresh=1" else "").asObject()
    suspend fun applyDisplays(cfg: JsonObject) = api.post("/api/displays/apply", cfg).asObject()
    suspend fun deleteDisplayProfile() = api.delete("/api/displays/profile")

    // --------------------------------------------------------- settings
    suspend fun settings() = api.get("/api/settings").asObject()
    suspend fun saveSettings(body: JsonObject) = api.put("/api/settings", body).asObject()
    suspend fun regenerateToken() = api.post("/api/settings/regenerate-token").asObject()
    suspend fun restartBackend() = api.post("/api/system/restart-backend")
    suspend fun audio() = api.get("/api/audio").asObject()
    suspend fun setAudio(mode: String, profile: String?, volume: Double? = null) =
        api.put("/api/audio", obj("mode" to mode, "profile" to profile, "volume" to volume).let { if (volume == null) it.without("volume") else it }).asObject()
    suspend fun audioTest() = api.post("/api/audio/test")
    suspend fun backups() = api.get("/api/backups").asObject()
    suspend fun createBackup() = api.post("/api/backups").asObject()
    suspend fun restoreBackup(name: String) = api.post("/api/backups/$name/restore", obj("restore_config" to false)).asObject()
    suspend fun deleteBackup(name: String) = api.delete("/api/backups/$name")

    // -------------------------------------------------- logs, diagnostics
    suspend fun logs(level: String = "", source: String = "", search: String = "", before: Long? = null, limit: Int = 200) =
        api.get("/api/logs" + q("level" to level, "source" to source, "q" to search, "before" to before, "limit" to limit)).asObject()
    suspend fun diagnostics() = api.get("/api/diagnostics").asObject()
    suspend fun hwVideo() = api.get("/api/diagnostics/hwvideo").asObject()
}

private fun JsonObject.int(key: String): Int? = this[key].int()
