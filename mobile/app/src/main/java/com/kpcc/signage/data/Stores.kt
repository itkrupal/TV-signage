package com.kpcc.signage.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.kpcc.signage.core.KJson
import com.kpcc.signage.core.ScreenState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM with a key generated inside the Android Keystore (hardware-backed where the phone has
 * it). The key cannot be exported, so the encrypted profiles are useless off this device.
 */
class SecureBox(private val alias: String = "kpcc-profiles") {
    private val ks by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    private fun key(): SecretKey {
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build())
        return gen.generateKey()
    }

    fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    fun decrypt(box: String): String {
        val (iv, ct) = box.split(':', limit = 2).map { Base64.decode(it, Base64.NO_WRAP) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(c.doFinal(ct), Charsets.UTF_8)
    }
}

@Serializable
data class LoginProfile(val id: String = UUID.randomUUID().toString(), val name: String, val username: String, val password: String)

/** Named username/password sets. Only ever written to disk encrypted. */
class ProfileStore(context: Context, private val box: SecureBox = SecureBox()) {
    private val prefs: SharedPreferences = context.getSharedPreferences("kpcc_profiles", Context.MODE_PRIVATE)
    private val _profiles = MutableStateFlow(load())
    val profiles: StateFlow<List<LoginProfile>> = _profiles

    private fun load(): List<LoginProfile> = prefs.getString("data", null)?.let {
        runCatching { KJson.decodeFromString(ListSerializer(LoginProfile.serializer()), box.decrypt(it)) }.getOrNull()
    } ?: emptyList()

    private fun save(list: List<LoginProfile>) {
        prefs.edit().putString("data", box.encrypt(KJson.encodeToString(ListSerializer(LoginProfile.serializer()), list))).apply()
        _profiles.value = list
    }

    fun upsert(p: LoginProfile) = save(_profiles.value.filter { it.id != p.id } + p)
    fun delete(id: String) = save(_profiles.value.filter { it.id != id })
    fun get(id: String?): LoginProfile? = _profiles.value.firstOrNull { it.id == id }
}

@Serializable
data class SavedServer(
    val host: String,
    val port: Int,
    val name: String = "KPCC Signage",
    val version: String = "",
    val lastProfileId: String? = null,
    val lastSeen: Long = 0,
    val addedManually: Boolean = false,
) {
    val key get() = "$host:$port"
    val baseUrl get() = "http://${if (host.contains(':')) "[$host]" else host}:$port"
}

/** Servers found or added, and which profile last signed in to each (no secrets here). */
class ServerStore(context: Context) {
    private val prefs = context.getSharedPreferences("kpcc_servers", Context.MODE_PRIVATE)
    private val _servers = MutableStateFlow(load())
    val servers: StateFlow<List<SavedServer>> = _servers

    private fun load(): List<SavedServer> = prefs.getString("data", null)?.let {
        runCatching { KJson.decodeFromString(ListSerializer(SavedServer.serializer()), it) }.getOrNull()
    } ?: emptyList()

    private fun save(list: List<SavedServer>) {
        prefs.edit().putString("data", KJson.encodeToString(ListSerializer(SavedServer.serializer()), list)).apply()
        _servers.value = list
    }

    fun get(key: String) = _servers.value.firstOrNull { it.key == key }
    fun upsert(s: SavedServer) {
        val old = get(s.key)
        save(_servers.value.filter { it.key != s.key } + s.copy(lastProfileId = s.lastProfileId ?: old?.lastProfileId,
            addedManually = s.addedManually || old?.addedManually == true))
    }
    fun rememberProfile(key: String, profileId: String?) { get(key)?.let { save(_servers.value.map { x -> if (x.key == key) x.copy(lastProfileId = profileId) else x }) } }
    fun remove(key: String) = save(_servers.value.filter { it.key != key })
    /** Forget a deleted profile everywhere. */
    fun dropProfile(id: String) = save(_servers.value.map { if (it.lastProfileId == id) it.copy(lastProfileId = null) else it })

    var scanPorts: String
        get() = prefs.getString("ports", "8080") ?: "8080"
        set(v) { prefs.edit().putString("ports", v).apply() }
}

/** Last known live state per server, from discovery (kept in memory). */
data class ServerStatus(val online: Boolean, val screens: List<ScreenState>, val method: String, val note: String?, val latencyMs: Long,
                        val link: Link = Link.Other)
