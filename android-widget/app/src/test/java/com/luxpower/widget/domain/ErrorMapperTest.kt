package com.luxpower.widget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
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
}
