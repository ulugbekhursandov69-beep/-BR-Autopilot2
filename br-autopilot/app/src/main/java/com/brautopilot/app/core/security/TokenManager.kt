package com.brautopilot.app.core.security

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Manages the API authentication token and optional outbound WSS relay token.
 * Stores only encrypted values via [SecretStore] and validates headers in constant time.
 */
class TokenManager(
    private val secretStore: SecretStore,
    private val secureRandom: SecureRandom = SecureRandom()
) {
    @Synchronized
    fun getOrCreateApiToken(): String {
        val existing = secretStore.getSecret(KEY_API_TOKEN)
        if (!existing.isNullOrBlank()) return existing
        return rotateApiToken()
    }

    @Synchronized
    fun rotateApiToken(): String {
        val raw = ByteArray(32)
        secureRandom.nextBytes(raw)
        val token = "bra_" + Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
        secretStore.putSecret(KEY_API_TOKEN, token)
        return token
    }

    @Synchronized
    fun verifyAuthorizationHeader(headerValue: String?): Boolean {
        if (headerValue.isNullOrBlank()) return false
        val prefix = "Bearer "
        if (!headerValue.startsWith(prefix, ignoreCase = true)) return false
        val candidate = headerValue.substring(prefix.length).trim()
        return verifyToken(candidate)
    }

    @Synchronized
    fun verifyToken(candidate: String?): Boolean {
        if (candidate.isNullOrBlank()) return false
        val expected = secretStore.getSecret(KEY_API_TOKEN) ?: return false
        val a = candidate.toByteArray(StandardCharsets.UTF_8)
        val b = expected.toByteArray(StandardCharsets.UTF_8)
        return MessageDigest.isEqual(a, b)
    }

    @Synchronized
    fun getRelayUrl(): String = secretStore.getSecret(KEY_RELAY_URL).orEmpty()

    @Synchronized
    fun setRelayUrl(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            secretStore.removeSecret(KEY_RELAY_URL)
        } else {
            secretStore.putSecret(KEY_RELAY_URL, trimmed)
        }
    }

    @Synchronized
    fun getRelayToken(): String = secretStore.getSecret(KEY_RELAY_TOKEN).orEmpty()

    @Synchronized
    fun setRelayToken(token: String) {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) {
            secretStore.removeSecret(KEY_RELAY_TOKEN)
        } else {
            secretStore.putSecret(KEY_RELAY_TOKEN, trimmed)
        }
    }

    fun maskToken(token: String): String {
        if (token.length <= 10) return "••••••••"
        return token.take(6) + "••••••" + token.takeLast(4)
    }

    companion object {
        const val KEY_API_TOKEN = "api_auth_token"
        const val KEY_RELAY_URL = "relay_wss_url"
        const val KEY_RELAY_TOKEN = "relay_auth_token"
    }
}
