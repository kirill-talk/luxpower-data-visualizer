package com.luxpower.widget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ErrorMapperTest {

    @Test
    fun dnsErrorsAreMappedWithoutRawText() {
        val e = ErrorMapper.fromThrowable(UnknownHostException("Unable to resolve host \"eu.luxpowertek.com\""))
        assertEquals(ErrorKind.NETWORK_DNS, e.kind)
        assertEquals("Немає з’єднання із сервером", e.message)
        assertFalse(e.message.contains("luxpowertek"))
    }

    @Test
    fun timeoutAndConnectErrors() {
        assertEquals(
            ErrorKind.NETWORK_TIMEOUT,
            ErrorMapper.fromThrowable(SocketTimeoutException("read timed out")).kind
        )
        assertEquals(
            ErrorKind.NETWORK_UNREACHABLE,
            ErrorMapper.fromThrowable(ConnectException("Connection refused")).kind
        )
    }

    @Test
    fun authErrors() {
        assertEquals(
            ErrorKind.AUTH,
            ErrorMapper.fromThrowable(RuntimeException("Incorrect username or password")).kind
        )
        assertEquals(ErrorKind.AUTH, ErrorMapper.fromHttp(401).kind)
    }

    @Test
    fun loginFailuresAreAuthNotNetwork() {
        // Direct-login failure text must not be masked as a network error:
        // this is what a stale/empty stored password used to look like.
        assertEquals(
            ErrorKind.AUTH,
            ErrorMapper.fromThrowable(IOException("Помилка входу. Перевірте логін і пароль")).kind
        )
        assertEquals(
            ErrorKind.AUTH,
            ErrorMapper.fromThrowable(
                IOException("Не задано логін або пароль · введіть їх у налаштуваннях")
            ).kind
        )
    }

    @Test
    fun httpAndMalformedResponsesAreServerErrors() {
        val http500 = ErrorMapper.fromThrowable(IOException("Luxpower повернув HTTP 500"))
        assertEquals(ErrorKind.SERVER, http500.kind)
        assertTrue(http500.message.contains("500"))
        assertEquals(
            ErrorKind.SERVER,
            ErrorMapper.fromThrowable(JSONException("Value < of type java.lang.String cannot be converted to JSONObject")).kind
        )
    }
}
