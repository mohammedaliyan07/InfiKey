package com.infikey.ai

import org.junit.Test
import kotlin.test.assertEquals

class CloudEndpointTest {

    @Test
    fun completionUrl_normalizesBareHost() {
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            CloudEndpoint("x", "x", "https://api.example.com", "k", "m").completionUrl()
        )
    }

    @Test
    fun completionUrl_keepsExistingChatPath() {
        assertEquals(
            "https://api.example.com/chat/completions",
            CloudEndpoint("x", "x", "https://api.example.com/chat/completions", "k", "m").completionUrl()
        )
    }
}
