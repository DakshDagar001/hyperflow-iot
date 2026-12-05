package com.hyper.flow.data

import android.database.sqlite.SQLiteConstraintException
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object PasswordHasher {
    private const val ITERATIONS = 120_000
    private const val KEY_BITS = 256

    fun newSalt(): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return Base64.encodeToString(salt, Base64.NO_WRAP)
    }

    fun hash(password: String, saltB64: String): String {
        val spec = PBEKeySpec(
            password.toCharArray(), Base64.decode(saltB64, Base64.NO_WRAP), ITERATIONS, KEY_BITS
        )
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        } finally {
            spec.clearPassword()
        }
    }

    fun verify(password: String, saltB64: String, expectedB64: String): Boolean =
        MessageDigest.isEqual(hash(password, saltB64).toByteArray(), expectedB64.toByteArray())
}

sealed interface AuthResult {
    data class Success(val user: UserEntity) : AuthResult
    data class Error(val message: String) : AuthResult
}

class AuthRepository(private val dao: UserDao, private val prefs: AppPrefs) {

    suspend fun signUp(name: String, email: String, password: String): AuthResult {
        val normalized = email.trim().lowercase()
        if (dao.findByEmail(normalized) != null) {
            return AuthResult.Error("An account with this email already exists on this device")
        }
        val salt = PasswordHasher.newSalt()
        val hash = withContext(Dispatchers.Default) { PasswordHasher.hash(password, salt) }
        val now = System.currentTimeMillis()
        val user = UserEntity(
            name = name.trim(), email = normalized,
            passwordHash = hash, salt = salt, createdAt = now, updatedAt = now
        )
        return try {
            dao.insert(user)
            prefs.setSession(user.id)
            AuthResult.Success(user)
        } catch (e: SQLiteConstraintException) {
            AuthResult.Error("An account with this email already exists on this device")
        }
    }

    suspend fun login(email: String, password: String): AuthResult {
        val user = dao.findByEmail(email.trim().lowercase())
        val ok = user != null && withContext(Dispatchers.Default) {
            PasswordHasher.verify(password, user.salt, user.passwordHash)
        }
        if (!ok || user == null) return AuthResult.Error("Incorrect email or password")
        prefs.setSession(user.id)
        return AuthResult.Success(user)
    }

    suspend fun logout() = prefs.clearSession()
}