package dev.t1m3.qplayer.desktop.kmp.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AiConfigTest {
    @Test
    fun bareLoopbackDoesNotRequireAnApiKey() {
        val config = AiConfig(endpoint = "127.0.0.1:9000/v1", model = "local-model").normalized()

        assertTrue(config.configured)
        assertEquals("http://127.0.0.1:9000/v1", config.endpoint)
        assertEquals("", config.key)
    }

    @Test
    fun anEndpointCanBeSavedBeforeAModelIsChosen() {
        val config = AiConfig(endpoint = "localhost:9000/v1").normalized()

        assertEquals("http://localhost:9000/v1", config.endpoint)
        assertFalse(config.configured)
    }

    @Test
    fun nonspecifiedSchemeIsNotInferredForRemoteHosts() {
        assertThrows(IllegalArgumentException::class.java) {
            AiConfig(endpoint = "example.com:9000/v1", key = "sample").normalized()
        }
    }
}
