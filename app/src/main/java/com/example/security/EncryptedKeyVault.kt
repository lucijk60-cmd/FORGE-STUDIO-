package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.net.URI
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore AES-256-GCM vault for provider API keys and runner tokens.
 * Secrets never leave the device in logs, Firestore documents, or exported ZIP archives.
 */
class EncryptedKeyVault(context: Context) {
    private val vaultDir = File(context.applicationContext.filesDir, "vault").apply { mkdirs() }
    private val vaultFile = File(vaultDir, "provider_secrets.enc")

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    @Synchronized
    fun saveSecret(secretId: String, rawValue: String) {
        val map = loadAllInternal().toMutableMap()
        if (rawValue.isBlank()) {
            map.remove(secretId)
        } else {
            map[secretId] = rawValue.trim()
        }
        persistAllInternal(map)
    }

    @Synchronized
    fun getSecret(secretId: String): String? {
        return loadAllInternal()[secretId]?.takeIf { it.isNotBlank() }
    }

    @Synchronized
    fun hasSecret(secretId: String): Boolean {
        return !getSecret(secretId).isNullOrBlank()
    }

    @Synchronized
    fun deleteSecret(secretId: String) {
        val map = loadAllInternal().toMutableMap()
        if (map.remove(secretId) != null) {
            persistAllInternal(map)
        }
    }

    @Synchronized
    fun clearAll() {
        if (vaultFile.exists()) {
            vaultFile.delete()
        }
    }

    @Synchronized
    fun getMaskedSecret(secretId: String): String {
        val secret = getSecret(secretId) ?: return ""
        return maskSecret(secret)
    }

    private fun loadAllInternal(): Map<String, String> {
        if (!vaultFile.exists()) return emptyMap()
        return try {
            val payload = vaultFile.readText(Charsets.UTF_8)
            val json = JSONObject(payload)
            val ivBytes = Base64.decode(json.getString("iv"), Base64.NO_WRAP)
            if (ivBytes.size !in 12..16) {
                Log.e(TAG, "Invalid GCM IV length detected in vault")
                return emptyMap()
            }
            val cipherBytes = Base64.decode(json.getString("ct"), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, ivBytes))
            val plain = String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
            val obj = JSONObject(plain)
            val out = mutableMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = obj.getString(k)
            }
            out
        } catch (e: AEADBadTagException) {
            Log.e(TAG, "Vault integrity check failed (AEAD tag mismatch)", e)
            emptyMap()
        } catch (e: Exception) {
            Log.e(TAG, "Unable to read encrypted vault", e)
            emptyMap()
        }
    }

    private fun persistAllInternal(map: Map<String, String>) {
        if (map.isEmpty()) {
            if (vaultFile.exists()) vaultFile.delete()
            return
        }
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(obj.toString().toByteArray(Charsets.UTF_8))
        val envelope = JSONObject().apply {
            put("v", 1)
            put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            put("ct", Base64.encodeToString(encrypted, Base64.NO_WRAP))
        }
        val tempFile = File(vaultDir, "provider_secrets.enc.tmp")
        tempFile.writeText(envelope.toString(), Charsets.UTF_8)
        if (!tempFile.renameTo(vaultFile)) {
            vaultFile.writeText(envelope.toString(), Charsets.UTF_8)
            tempFile.delete()
        }
    }

    companion object {
        private const val TAG = "EncryptedKeyVault"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "forge_studio_vault_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128

        fun maskSecret(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            if (trimmed.length <= 8) return "••••••••"
            return "${trimmed.take(4)}••••••••${trimmed.takeLast(4)}"
        }

        fun isBlockedPrivateHost(rawHost: String): Boolean {
            val host = rawHost.trim().lowercase().removePrefix("[").removeSuffix("]")
            if (host.isBlank()) return true
            if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".internal")) {
                return true
            }
            if (host == "127.0.0.1" || host == "0.0.0.0" || host == "::1" || host == "::") {
                return true
            }
            if (host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.") ||
                host.startsWith("169.254.") || host.startsWith("fe80:") ||
                host.startsWith("fc") || host.startsWith("fd")
            ) {
                return true
            }
            val ipv4 = host.split('.')
            if (ipv4.size == 4) {
                val a = ipv4[0].toIntOrNull()
                val b = ipv4[1].toIntOrNull()
                if (a == 172 && b != null && b in 16..31) return true
                if (a == 100 && b != null && b in 64..127) return true
                if (a == 0) return true
            }
            return try {
                val addr = InetAddress.getByName(host)
                addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isAnyLocalAddress
            } catch (_: Exception) {
                false
            }
        }

        /**
         * SSRF protection for external provider & runner endpoints:
         * enforces HTTPS, rejects embedded userinfo, and blocks loopback/link-local/private/CGNAT hosts.
         */
        fun validateExternalHttpsUrl(rawUrl: String, allowLocalhost: Boolean = false): Result<String> {
            val trimmed = rawUrl.trim().trimEnd('/')
            if (trimmed.isBlank()) return Result.failure(IllegalArgumentException("URL cannot be empty"))
            val uri = try {
                URI(trimmed)
            } catch (e: Exception) {
                return Result.failure(IllegalArgumentException("Invalid URL syntax"))
            }
            if (uri.userInfo != null) {
                return Result.failure(IllegalArgumentException("Embedded URL credentials are not allowed"))
            }
            val scheme = uri.scheme?.lowercase() ?: ""
            if (scheme != "https" && !(allowLocalhost && scheme == "http")) {
                return Result.failure(IllegalArgumentException("Only HTTPS URLs are permitted for external endpoints"))
            }
            val host = uri.host ?: return Result.failure(IllegalArgumentException("Missing host"))
            if (!allowLocalhost && isBlockedPrivateHost(host)) {
                return Result.failure(IllegalArgumentException("Private, loopback, or internal network addresses are blocked (SSRF protection)"))
            }
            return Result.success(trimmed)
        }

        fun sanitizeForExportOrLogs(text: String, knownSecrets: Collection<String>): String {
            var sanitized = text
            knownSecrets.filter { it.length >= 6 }.forEach { secret ->
                sanitized = sanitized.replace(secret, "[REDACTED_SECRET]")
            }
            return sanitized
        }
    }
}
