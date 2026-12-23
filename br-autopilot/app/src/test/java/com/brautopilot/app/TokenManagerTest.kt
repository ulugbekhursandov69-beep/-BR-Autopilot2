package com.brautopilot.app

import com.brautopilot.app.core.security.SecretStore
import com.brautopilot.app.core.security.TokenManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemorySecretStore : SecretStore {
    private val map = mutableMapOf<String, String>()
    override fun getSecret(key: String): String? = map[key]
    override fun putSecret(key: String, value: String) {
        map[key] = value
    }
    override fun removeSecret(key: String) {
        map.remove(key)
    }
}

class TokenManagerTest {

    @Test
    fun createsPersistsAndVerifiesToken() {
        val manager = TokenManager(InMemorySecretStore())
        val token = manager.getOrCreateApiToken()
        assertTrue(token.startsWith("bra_"))
        assertEquals(token, manager.getOrCreateApiToken())

        assertTrue(manager.verifyAuthorizationHeader("Bearer $token"))
        assertTrue(manager.verifyAuthorizationHeader("bearer $token"))
        assertFalse(manager.verifyAuthorizationHeader("Basic $token"))
        assertFalse(manager.verifyAuthorizationHeader("Bearer wrong_token"))
        assertFalse(manager.verifyAuthorizationHeader(null))
    }

    @Test
    fun rotateInvalidatesPreviousToken() {
        val manager = TokenManager(InMemorySecretStore())
        val oldToken = manager.getOrCreateApiToken()
        val newToken = manager.rotateApiToken()

        assertNotEquals(oldToken, newToken)
        assertFalse(manager.verifyToken(oldToken))
        assertTrue(manager.verifyToken(newToken))
    }

    @Test
    fun masksTokenSafely() {
        val manager = TokenManager(InMemorySecretStore())
        val token = manager.getOrCreateApiToken()
        val masked = manager.maskToken(token)
        assertFalse(masked == token)
        assertTrue(masked.contains("••••••"))
    }
}
