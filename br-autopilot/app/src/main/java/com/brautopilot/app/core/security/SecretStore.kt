package com.brautopilot.app.core.security

/**
 * Abstraction for storing secrets securely (backed by Android Keystore AES-256-GCM at runtime).
 */
interface SecretStore {
    fun getSecret(key: String): String?
    fun putSecret(key: String, value: String)
    fun removeSecret(key: String)
}
