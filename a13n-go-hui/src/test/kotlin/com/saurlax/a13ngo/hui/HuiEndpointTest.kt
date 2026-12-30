package com.saurlax.a13ngo.hui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class HuiEndpointTest {
    @Test
    fun loginUrlRoundTripsApiKey() {
        val endpoint = HuiEndpoint("http://127.0.0.1:43123", "key with/slash")

        assertEquals("Bearer key with/slash", endpoint.authorization)
        assertEquals(
            endpoint,
            HuiEndpoint.fromLoginUrl(endpoint.browserUrl),
        )
    }

    @Test
    fun loginLinkKeepsAuthenticationSeparateFromThreadRouting() {
        val link = "https://hui.example.test:8443/threads/thread-1?view=chat#api_key=a%2Bb%20c"
        assertEquals(HuiEndpoint("https://hui.example.test:8443", "a+b c"), HuiEndpoint.fromLoginUrl(link))
        assertFailsWith<IllegalArgumentException> { HuiEndpoint("https://hui.example.test/threads/thread-1") }
        assertFailsWith<IllegalArgumentException> { HuiEndpoint.fromLoginUrl("https://user@hui.example.test/threads/1") }
    }

    @Test
    fun endpointWithoutKeyIsUnauthenticated() {
        val endpoint = HuiEndpoint.fromLoginUrl("https://hui.example.test/")

        assertEquals("https://hui.example.test", endpoint.origin)
        assertNull(endpoint.apiKey)
        assertNull(endpoint.authorization)
        assertEquals("https://hui.example.test", endpoint.browserUrl)
    }
}
