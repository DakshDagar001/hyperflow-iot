package com.hyper.flow.device

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.security.MessageDigest

/** Persists only the next WPA2 setup credential, encrypted with an Android Keystore AES key. */
object SetupSecretVault {
    private const val KEY_ALIAS = "hyperflow_setup_secret_v1"
    private const val PREFS = "hyperflow_secure_pairing"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build())
            generateKey()
        }
    }
    private fun preferenceKey(ssid: String): String = MessageDigest.getInstance("SHA-256").digest(ssid.toByteArray())
        .joinToString("") { "%02x".format(it) }

    fun save(context: Context, ssid: String, secret: String) {
        write(context, preferenceKey(ssid), secret)
    }

    fun savePending(context: Context, ssid: String, secret: String) {
        write(context, "${preferenceKey(ssid)}_pending", secret)
    }

    private fun write(context: Context, preferenceKey: String, secret: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val blob = cipher.iv + cipher.doFinal(secret.toByteArray(Charsets.UTF_8))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(preferenceKey, android.util.Base64.encodeToString(blob, android.util.Base64.NO_WRAP)).apply()
    }

    private fun readKey(context: Context, keyName: String): String? = runCatching {
        val blob = android.util.Base64.decode(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(keyName, null), android.util.Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob.copyOfRange(0, 12))) }
        String(cipher.doFinal(blob.copyOfRange(12, blob.size)), Charsets.UTF_8)
    }.getOrNull()

    fun read(context: Context, ssid: String): String? = readKey(context, preferenceKey(ssid))
    fun readPending(context: Context, ssid: String): String? = readKey(context, "${preferenceKey(ssid)}_pending")
    fun promotePending(context: Context, ssid: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pending = readPending(context, ssid) ?: return
        save(context, ssid, pending)
        prefs.edit().remove("${preferenceKey(ssid)}_pending").apply()
    }
}
