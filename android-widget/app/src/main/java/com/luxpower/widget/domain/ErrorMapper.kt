package com.luxpower.widget.domain

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

enum class ErrorKind { NETWORK_DNS, NETWORK_TIMEOUT, NETWORK_UNREACHABLE, AUTH, SERVER, UNKNOWN }

data class UserError(val kind: ErrorKind, val message: String)

/** Maps technical failures to short user-facing texts. Raw exception text never reaches the UI. */
object ErrorMapper {

    fun fromThrowable(e: Throwable): UserError {
        val msg = (e.message ?: "").lowercase()
        return when {
            e is UnknownHostException || msg.contains("unable to resolve host") || msg.contains("no address associated") ->
                UserError(ErrorKind.NETWORK_DNS, "Немає з’єднання із сервером")
            e is SocketTimeoutException || msg.contains("timed out") || msg.contains("timeout") ->
                UserError(ErrorKind.NETWORK_TIMEOUT, "Сервер не відповів вчасно")
            e is ConnectException || msg.contains("connection refused") || msg.contains("network is unreachable") || msg.contains("failed to connect") ->
                UserError(ErrorKind.NETWORK_UNREACHABLE, "Немає мережі або сервер недоступний")
            msg.contains("unauthorized") || msg.contains("unlogin") || msg.contains("session expired") ||
                msg.contains("incorrect username") || msg.contains("login_error") ||
                msg.contains("помилка входу") || msg.contains("не задано пароль") ||
                msg.contains("не задано логін") || e.javaClass.simpleName.contains("Auth") ->
                UserError(ErrorKind.AUTH, "Сесія минула · перевірте логін і пароль")
            msg.contains("повернув http") -> {
                val code = msg.substringAfterLast("http ").trim().toIntOrNull()
                if (code != null) fromHttp(code) else UserError(ErrorKind.SERVER, "Сервер недоступний")
            }
            e.javaClass.simpleName.contains("JSON") ->
                UserError(ErrorKind.SERVER, "Сервер повернув неочікувану відповідь")
            else -> UserError(ErrorKind.UNKNOWN, "Помилка мережі · показано збережені дані")
        }
    }

    fun fromHttp(code: Int): UserError = when (code) {
        401, 403 -> UserError(ErrorKind.AUTH, "Сесія минула · перевірте логін і пароль")
        in 400..499 -> UserError(ErrorKind.SERVER, "Сервер відхилив запит ($code)")
        else -> UserError(ErrorKind.SERVER, "Сервер недоступний ($code)")
    }
}
