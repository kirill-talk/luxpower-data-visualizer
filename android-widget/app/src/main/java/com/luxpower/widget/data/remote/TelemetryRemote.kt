package com.luxpower.widget.data.remote

import com.luxpower.widget.domain.RawTelemetry
import java.io.IOException

/** Session expired (401 / UNLOGIN_ERROR / HTML login redirect): caller should re-login once and retry. */
class AuthExpiredException(message: String = "Session expired") : IOException(message)

data class LoginResult(
    val cookie: String,
    val defaultSerial: String = ""
)

interface TelemetryRemote {
    fun login(account: String, password: String): LoginResult

    /** @throws AuthExpiredException when the session is no longer valid. */
    fun fetchLive(cookie: String, serial: String): RawTelemetry
}
