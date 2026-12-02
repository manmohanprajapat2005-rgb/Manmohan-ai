package com.badshah.ai.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * API key ko plain text mein SharedPreferences mein rakhne ke bajaye Android Keystore (AES-GCM) se encrypt karta hai.
 * Kuch OEM phones par Keystore kabhi-kabhi fail hota hai, isliye har step try/catch mein hai aur
 * fail hone par "p:" prefix ke saath plain value save hoti hai taaki key kabhi gum na ho.
 */
object SecureBox {
    private const val ALIAS = "badshah_key_v1"
    private const val PROVIDER = "AndroidKeyStore"
    private const val ENC = "e:"
    private const val PLAIN = "p:"

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun seal(plain: String): String {
        if (plain.isEmpty()) return ""
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, secretKey())
            val iv = c.iv
            val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
            ENC + Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
        } catch (e: Exception) {
            PLAIN + plain
        }
    }

    fun open(stored: String): String {
        if (stored.isEmpty()) return ""
        return try {
            when {
                stored.startsWith(PLAIN) -> stored.removePrefix(PLAIN)
                stored.startsWith(ENC) -> {
                    val parts = stored.removePrefix(ENC).split(":")
                    if (parts.size != 2) return ""
                    val iv = Base64.decode(parts[0], Base64.NO_WRAP)
                    val ct = Base64.decode(parts[1], Base64.NO_WRAP)
                    val c = Cipher.getInstance("AES/GCM/NoPadding")
                    c.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
                    String(c.doFinal(ct), Charsets.UTF_8)
                }
                else -> stored            // purana (v1.2) plain key: migrate ho jayegi agle save par
            }
        } catch (e: Exception) {
            ""                            // decrypt fail (e.g. backup restore): user se dobara login karwayenge
        }
    }
}
