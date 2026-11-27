package com.kpcc.signage.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * The admin API is loosely typed JSON (the web admin is plain JS). The app keeps responses as
 * [JsonObject]s and edits copies, so fields it does not know about are sent back untouched.
 */
val KJson = Json { ignoreUnknownKeys = true; explicitNulls = true; encodeDefaults = true }

fun JsonElement?.obj(): JsonObject? = this as? JsonObject
fun JsonElement?.arr(): JsonArray = (this as? JsonArray) ?: JsonArray(emptyList())
private fun JsonElement?.prim(): JsonPrimitive? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }

fun JsonElement?.str(): String? = prim()?.let { if (it.isString) it.content else it.content }
fun JsonElement?.dbl(): Double? = prim()?.let { it.doubleOrNull ?: it.booleanOrNull?.let { b -> if (b) 1.0 else 0.0 } }
fun JsonElement?.long(): Long? = prim()?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
fun JsonElement?.int(): Int? = long()?.toInt()
fun JsonElement?.bool(): Boolean? = prim()?.let { it.booleanOrNull ?: it.doubleOrNull?.let { d -> d != 0.0 } }

operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)
operator fun JsonElement?.get(index: Int): JsonElement? = (this as? JsonArray)?.getOrNull(index)

fun JsonElement?.s(key: String, def: String = ""): String = this[key].str() ?: def
fun JsonElement?.i(key: String, def: Int = 0): Int = this[key].int() ?: def
fun JsonElement?.d(key: String, def: Double = 0.0): Double = this[key].dbl() ?: def
fun JsonElement?.b(key: String, def: Boolean = false): Boolean = this[key].bool() ?: def
fun JsonElement?.o(key: String): JsonObject = this[key].obj() ?: JsonObject(emptyMap())
fun JsonElement?.a(key: String): JsonArray = this[key].arr()
fun JsonElement?.isNull(key: String): Boolean = this[key] == null || this[key] is JsonNull

/** Converts plain Kotlin values (maps, lists, numbers…) to JSON. */
fun jsonOf(v: Any?): JsonElement = when (v) {
    null -> JsonNull
    is JsonElement -> v
    is String -> JsonPrimitive(v)
    is Number -> JsonPrimitive(v)
    is Boolean -> JsonPrimitive(v)
    is Map<*, *> -> JsonObject(v.entries.associate { (k, x) -> k.toString() to jsonOf(x) })
    is Iterable<*> -> JsonArray(v.map { jsonOf(it) })
    is Array<*> -> JsonArray(v.map { jsonOf(it) })
    else -> JsonPrimitive(v.toString())
}

fun obj(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject(pairs.associate { (k, v) -> k to jsonOf(v) })

/** Returns a copy with [key] set (or removed when [value] is `Unset`). */
fun JsonObject.with(key: String, value: Any?): JsonObject = JsonObject(toMutableMap().apply { put(key, jsonOf(value)) })
fun JsonObject.with(vararg pairs: Pair<String, Any?>): JsonObject =
    JsonObject(toMutableMap().apply { pairs.forEach { (k, v) -> put(k, jsonOf(v)) } })
fun JsonObject.without(vararg keys: String): JsonObject = JsonObject(toMutableMap().apply { keys.forEach { remove(it) } })

/** Copy with a nested object merged: `merge("bar", "speed" to 2)`. */
fun JsonObject.merge(key: String, vararg pairs: Pair<String, Any?>): JsonObject = with(key, o(key).with(*pairs))

/** Deep merge of [over] onto [base] (objects recurse, anything else replaces). */
fun deepMerge(base: JsonObject, over: JsonObject?): JsonObject {
    if (over == null) return base
    val m = base.toMutableMap()
    for ((k, v) in over) {
        val b = m[k]
        m[k] = if (b is JsonObject && v is JsonObject) deepMerge(b, v) else v
    }
    return JsonObject(m)
}

fun JsonArray.objects(): List<JsonObject> = mapNotNull { it as? JsonObject }
fun JsonArray.strings(): List<String> = mapNotNull { it.str() }

fun parseJson(text: String): JsonElement = KJson.parseToJsonElement(text)
