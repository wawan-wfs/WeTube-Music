package com.wfsproject.wetubemusic.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.serialization.Serializable
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Small secrets (the sign-in, scrobbling tokens), encrypted with a key that never leaves the device's keystore. */
class Vault(context: Context) {
    private val dir = File(context.filesDir, "vault").apply { mkdirs() }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    fun put(name: String, value: String?) {
        val file = File(dir, name)
        if (value == null) {
            file.delete()
            return
        }
        runCatching {
            val c = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, key()) }
            file.writeText(Base64.encodeToString(c.iv + c.doFinal(value.toByteArray()), Base64.NO_WRAP))
        }
    }

    fun get(name: String): String? = runCatching {
        val raw = Base64.decode(File(dir, name).takeIf { it.exists() }?.readText() ?: return null, Base64.NO_WRAP)
        val c = Cipher.getInstance(MODE).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12)) }
        String(c.doFinal(raw, 12, raw.size - 12))
    }.getOrNull()

    private companion object {
        const val ALIAS = "wetube-music"
        const val MODE = "AES/GCM/NoPadding"
    }
}

/** A signed-in YouTube Music session: its cookies, as the sign-in page left them. */
@Serializable
data class Session(val cookie: String, val visitorData: String? = null) {
    fun get(name: String): String? = cookie.split(';').map { it.trim() }.firstOrNull { it.startsWith("$name=") }?.substring(name.length + 1)

    val valid: Boolean get() = listOf("SAPISID", "__Secure-1PAPISID", "__Secure-3PAPISID").any { !get(it).isNullOrBlank() }

    /** The `SAPISIDHASH` authorization the web clients send. */
    fun authorization(origin: String, seconds: Long): String =
        listOf("SAPISIDHASH" to "SAPISID", "SAPISID1PHASH" to "__Secure-1PAPISID", "SAPISID3PHASH" to "__Secure-3PAPISID")
            .mapNotNull { (scheme, name) -> get(name)?.let { "$scheme ${seconds}_${sha1("$seconds $it $origin")}" } }
            .joinToString(" ")

    /**
     * The session with the cookies a response replaced. Google treats a copy that never
     * takes the new ones as stolen. Deletions are left out: a revoked session shows by its answers.
     */
    fun updated(setCookies: List<String>): Session {
        val jar = LinkedHashMap<String, String>()
        cookie.split(';').forEach { kv -> kv.trim().split('=', limit = 2).takeIf { it.size == 2 }?.let { jar[it[0]] = it[1] } }
        for (line in setCookies) {
            val parts = line.split(';').map { it.trim() }
            val (name, value) = parts.first().split('=', limit = 2).takeIf { it.size == 2 } ?: continue
            val attrs = parts.drop(1).associate { a -> a.substringBefore('=').lowercase() to a.substringAfter('=', "") }
            val wide = attrs["domain"]?.trimStart('.')?.equals("youtube.com", true) == true
            val gone = value.isEmpty() || (attrs["max-age"]?.toLongOrNull() ?: 1) <= 0
            if (wide && !gone) jar[name] = value
        }
        return copy(cookie = jar.entries.joinToString("; ") { "${it.key}=${it.value}" })
    }

    companion object {
        fun sha1(s: String): String = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
