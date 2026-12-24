package com.wfsproject.wetubemusic.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

val AppJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    coerceInputValues = true
}

/** A JSON value that can be walked without checking: a missing step is just null again. */
@JvmInline
value class J(val e: JsonElement?) {
    operator fun get(key: String): J = J((e as? JsonObject)?.get(key))
    operator fun get(index: Int): J = J((e as? JsonArray)?.getOrNull(index))

    val isNull: Boolean get() = e == null || e is JsonNull
    val list: List<J> get() = (e as? JsonArray)?.map { J(it) }.orEmpty()
    val str: String? get() = (e as? JsonPrimitive)?.takeIf { it.isString }?.content
    val text: String? get() = (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
    val int: Int? get() = long?.toInt()
    val long: Long? get() = (e as? JsonPrimitive)?.let { it.longOrNull ?: it.content.toLongOrNull() }
    val double: Double? get() = (e as? JsonPrimitive)?.doubleOrNull
    val bool: Boolean? get() = (e as? JsonPrimitive)?.booleanOrNull

    /** The first string kept under [key] anywhere below this value. */
    fun findString(key: String): String? = when (e) {
        is JsonObject -> J(e[key]).str ?: e.values.firstNotNullOfOrNull { J(it).findString(key) }
        is JsonArray -> e.firstNotNullOfOrNull { J(it).findString(key) }
        else -> null
    }

    /** The first value kept under [key] anywhere below this value. */
    fun find(key: String): J? = when (e) {
        is JsonObject -> e[key]?.let { J(it) } ?: e.values.firstNotNullOfOrNull { J(it).find(key) }
        is JsonArray -> e.firstNotNullOfOrNull { J(it).find(key) }
        else -> null
    }

    /** Every value kept under [key] anywhere below this value. */
    fun findAll(key: String, out: MutableList<J> = mutableListOf()): List<J> {
        when (e) {
            is JsonObject -> e.forEach { (k, v) -> if (k == key) out += J(v) else J(v).findAll(key, out) }
            is JsonArray -> e.forEach { J(it).findAll(key, out) }
            else -> {}
        }
        return out
    }

    companion object {
        fun parse(text: String): J = J(AppJson.parseToJsonElement(text))
    }
}
