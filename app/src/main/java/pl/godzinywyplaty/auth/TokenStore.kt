package pl.godzinywyplaty.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class Tokens(val refresh: String, val email: String)

/** The seam that lets AuthClient run in a JVM test without Android Keystore. */
internal interface TokenStorage {
    fun load(): Tokens?
    fun save(tokens: Tokens)
    fun clear()
}

/**
 * Refresh token under an AndroidKeyStore AES-256-GCM key; `iv||ciphertext`, base64, in the
 * "gw_auth" prefs file — the one file excluded from Auto Backup (res/xml/backup_rules.xml).
 * The access token never touches disk.
 */
internal class TokenStore(context: Context) : TokenStorage {

    private val prefs = context.applicationContext
        .getSharedPreferences("gw_auth", Context.MODE_PRIVATE)

    override fun load(): Tokens? {
        val blob = prefs.getString(KEY, null) ?: return null
        return try {
            val raw = Base64.decode(blob, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, IV_SIZE))
            val json = JSONObject(String(cipher.doFinal(raw, IV_SIZE, raw.size - IV_SIZE), Charsets.UTF_8))
            Tokens(json.getString("refresh"), json.optString("email"))
        } catch (e: Exception) {
            clear() // keystore reset or corrupt blob = logged out, never a crash
            null
        }
    }

    override fun save(tokens: Tokens) {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val body = JSONObject().put("refresh", tokens.refresh).put("email", tokens.email).toString()
        val blob = Base64.encodeToString(cipher.iv + cipher.doFinal(body.toByteArray()), Base64.NO_WRAP)
        prefs.edit().putString(KEY, blob).commit()
    }

    override fun clear() {
        prefs.edit().remove(KEY).commit()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
        }.generateKey()
    }

    private companion object {
        const val KEY = "tokens_v1"
        const val ALIAS = "gw_tokens"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}
