package com.luxpower.widget.data.remote

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class DirectLuxpowerRemoteTest {

    private lateinit var server: MockWebServer
    private lateinit var remote: DirectLuxpowerRemote

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        remote = DirectLuxpowerRemote(
            baseUrl = server.url("/").toString(),
            client = OkHttpClient()
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun loginFollowsWebThenApiFlow() {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", "/WManage/")
                .setHeader("Set-Cookie", "JSESSIONID=abc123; Path=/WManage; HttpOnly")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":true,"plants":[{"inverters":[{"serialNum":"SN123"}]}]}""")
        )

        val result = remote.login("user@example.com", "secret")

        assertTrue(result.cookie.contains("JSESSIONID=abc123"))
        assertEquals("SN123", result.defaultSerial)

        val first = server.takeRequest()
        assertEquals("/WManage/web/login", first.path)
        assertTrue(first.body.readUtf8().contains("account=user%40example.com"))
        val second = server.takeRequest()
        assertEquals("/WManage/api/login", second.path)
        assertTrue(second.getHeader("Cookie")?.contains("JSESSIONID=abc123") == true)
    }

    @Test
    fun fetchLiveParsesRuntimeAndDetectsUnlogin() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"soc":82,"vBat":506,"pCharge":1248,"vacr":2374}""")
        )
        val raw = remote.fetchLive("JSESSIONID=abc123", "SN123")
        assertEquals(82, raw.soc)
        assertEquals(50.6, raw.voltageVolts!!, 0.001)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"msg":"UNLOGIN_ERROR"}""")
        )
        try {
            remote.fetchLive("JSESSIONID=abc123", "SN123")
            fail("expected AuthExpiredException")
        } catch (_: AuthExpiredException) {
        }
    }
}
