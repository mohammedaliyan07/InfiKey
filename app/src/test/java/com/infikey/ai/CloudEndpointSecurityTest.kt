package com.infikey.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The cleartext guard decides where API keys are allowed to travel — keep it honest. */
class CloudEndpointSecurityTest {

    private fun engineFor(baseUrl: String) =
        CloudEngine(CloudEndpoint("t", "t", baseUrl, "key", "model"))

    @Test
    fun `plain http to public hosts is refused`() {
        assertThrows(IllegalArgumentException::class.java) {
            engineFor("http://api.example.com/v1").requireCleartextSafe("http://api.example.com/v1")
        }
        assertThrows(IllegalArgumentException::class.java) {
            engineFor("http://api.groq.com/openai/v1").requireCleartextSafe("http://api.groq.com/openai/v1")
        }
    }

    @Test
    fun `plain http to localhost and LAN is allowed (Ollama, LM Studio)`() {
        // must not throw
        engineFor("http://localhost:11434/v1").requireCleartextSafe("http://localhost:11434/v1")
        engineFor("http://127.0.0.1:8080/v1").requireCleartextSafe("http://127.0.0.1:8080/v1")
        engineFor("http://192.168.1.5:11434/v1").requireCleartextSafe("http://192.168.1.5:11434/v1")
        engineFor("http://10.0.0.5:8080/v1").requireCleartextSafe("http://10.0.0.5:8080/v1")
        engineFor("http://172.20.1.2:1234/v1").requireCleartextSafe("http://172.20.1.2:1234/v1")
    }

    @Test
    fun `https is always allowed`() {
        engineFor("https://api.groq.com/openai/v1").requireCleartextSafe("https://api.groq.com/openai/v1")
    }
}
