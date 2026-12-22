package com.demalet.minitransport

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.demalet.minitransport.core.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Reglages, records et partie en cours, sur le telephone seulement. */
class Store(context: Context) {
    private val p = context.getSharedPreferences("mini", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    var volume: Float get() = p.getFloat("volume", .8f); set(v) = p.edit().putFloat("volume", v).apply()
    var haptics: Boolean get() = p.getBoolean("haptics", true); set(v) = p.edit().putBoolean("haptics", v).apply()
    /** Le doigt deplace la carte, seul le S Pen trace. */
    var penOnly: Boolean get() = p.getBoolean("penOnly", false); set(v) = p.edit().putBoolean("penOnly", v).apply()
    var lessons: Int get() = p.getInt("lessons", 0); set(v) = p.edit().putInt("lessons", v).apply()

    /** Moyens de transport deja apprivoises, un bit chacun. */
    var tips: Int get() = p.getInt("tips", 0); set(v) { if (v != tips) p.edit().putInt("tips", v).apply() }

    fun best(city: String) = p.getInt("best_$city", 0)
    fun record(city: String, n: Int) { if (n > best(city)) p.edit().putInt("best_$city", n).apply() }
    /** Somme des records : c'est elle qui ouvre les villes. */
    fun total() = CITIES.sumOf { best(it.id) }
    /** 0 suit le telephone, 1 clair, 2 sombre. */
    var theme: Int get() = p.getInt("theme", 0); set(v) = p.edit().putInt("theme", v).apply()

    fun save(s: GameState?) {
        if (s == null || s.phase == Phase.OVER) p.edit().remove("game").apply()
        else p.edit().putString("game", json.encodeToString(s)).apply()
    }
    fun load(): GameState? = p.getString("game", null)?.let { runCatching { json.decodeFromString<GameState>(it) }.getOrNull() }

    // Jeton GitHub en lecture seule, chiffre par une cle qui ne quitte pas le telephone.
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("github", null) as SecretKey?)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("github", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    var token: String?
        get() = p.getString("token", null)?.let { t ->
            runCatching {
                val raw = Base64.decode(t, Base64.NO_WRAP)
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
                String(c.doFinal(raw, 12, raw.size - 12))
            }.getOrNull()
        }
        set(v) {
            if (v.isNullOrBlank()) { p.edit().remove("token").apply(); return }
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
            p.edit().putString("token", Base64.encodeToString(c.iv + c.doFinal(v.trim().toByteArray()), Base64.NO_WRAP)).apply()
        }
}
