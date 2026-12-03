package com.personal.utility

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object ApiKeyCrypto {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "wanexus_api_vault_v1"
    private const val PREFIX_KEYSTORE = "ENC_V1:"
    private const val PREFIX_FALLBACK = "ENC_V2:"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12

    fun isEncrypted(stored: String): Boolean {
        val clean = stored.trim()
        return clean.startsWith(PREFIX_KEYSTORE) || clean.startsWith(PREFIX_FALLBACK)
    }

    fun isMaskedPlaceholder(input: String): Boolean {
        return input.trim().startsWith("🔒")
    }

    fun maskEncryptedLabel(plainKey: String): String {
        val clean = plainKey.trim()
        if (clean.isEmpty()) return ""
        val tail = if (clean.length > 4) clean.takeLast(4) else clean
        return "🔒 Encrypted Key (••••$tail)"
    }

    fun keyTailOnly(plainKey: String): String {
        val clean = plainKey.trim()
        if (clean.isEmpty()) return ""
        val tail = if (clean.length > 4) clean.takeLast(4) else clean
        return "••••$tail"
    }

    fun encrypt(context: Context, plain: String): String {
        val clean = plain.trim()
        if (clean.isEmpty()) return ""
        if (isEncrypted(clean)) return clean
        if (isMaskedPlaceholder(clean)) return clean
        val plainBytes = clean.toByteArray(StandardCharsets.UTF_8)

        try {
            val key = getOrCreateKeystoreKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plainBytes)
            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val ctB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
            return "$PREFIX_KEYSTORE$ivB64:$ctB64"
        } catch (_: Exception) {
        }

        return try {
            val iv = ByteArray(IV_BYTES)
            SecureRandom().nextBytes(iv)
            val fallbackKey = deriveDeviceBoundKey(context)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, fallbackKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            val cipherBytes = cipher.doFinal(plainBytes)
            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val ctB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
            "$PREFIX_FALLBACK$ivB64:$ctB64"
        } catch (_: Exception) {
            clean
        }
    }

    fun decrypt(context: Context, stored: String): String {
        val clean = stored.trim()
        if (clean.isEmpty()) return ""
        if (clean.startsWith(PREFIX_KEYSTORE)) {
            return try {
                val payload = clean.removePrefix(PREFIX_KEYSTORE)
                val sep = payload.indexOf(':')
                if (sep <= 0) return ""
                val iv = Base64.decode(payload.substring(0, sep), Base64.NO_WRAP)
                val ct = Base64.decode(payload.substring(sep + 1), Base64.NO_WRAP)
                val key = getOrCreateKeystoreKey()
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                String(cipher.doFinal(ct), StandardCharsets.UTF_8).trim()
            } catch (_: Exception) {
                ""
            }
        }
        if (clean.startsWith(PREFIX_FALLBACK)) {
            return try {
                val payload = clean.removePrefix(PREFIX_FALLBACK)
                val sep = payload.indexOf(':')
                if (sep <= 0) return ""
                val iv = Base64.decode(payload.substring(0, sep), Base64.NO_WRAP)
                val ct = Base64.decode(payload.substring(sep + 1), Base64.NO_WRAP)
                val fallbackKey = deriveDeviceBoundKey(context)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, fallbackKey, GCMParameterSpec(GCM_TAG_BITS, iv))
                String(cipher.doFinal(ct), StandardCharsets.UTF_8).trim()
            } catch (_: Exception) {
                ""
            }
        }
        return clean
    }

    private fun getOrCreateKeystoreKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER)
        ks.load(null)
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        kg.init(spec)
        return kg.generateKey()
    }

    private fun deriveDeviceBoundKey(context: Context): SecretKeySpec {
        val seed = "${context.packageName}|${Build.BOARD}|${Build.BRAND}|${Build.MODEL}|wanexus_vault"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(StandardCharsets.UTF_8))
        return SecretKeySpec(digest, "AES")
    }
}
