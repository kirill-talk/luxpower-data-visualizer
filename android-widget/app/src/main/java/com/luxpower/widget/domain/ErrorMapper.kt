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
                UserError(ErrorKind.NETWORK_DNS, "Нет соединения с сервером")
            e is SocketTimeoutException || msg.contains("timed out") || msg.contains("timeout") ->
                UserError(ErrorKind.NETWORK_TIMEOUT, "Сервер не ответил вовремя")
            e is ConnectException || msg.contains("connection refused") || msg.contains("network is unreachable") || msg.contains("failed to connect") ->
                UserError(ErrorKind.NETWORK_UNREACHABLE, "Нет сети или сервер недоступен")
            msg.contains("unauthorized") || msg.contains("unlogin") || msg.contains("session expired") ||
                msg.contains("incorrect username") || msg.contains("login_error") || e.javaClass.simpleName.contains("Auth") ->
                UserError(ErrorKind.AUTH, "Сессия истекла · проверьте логин и пароль")
            else -> UserError(ErrorKind.UNKNOWN, "Ошибка сети · показаны сохранённые данные")
        }
    }

    fun fromHttp(code: Int): UserError = when (code) {
        401, 403 -> UserError(ErrorKind.AUTH, "Сессия истекла · проверьте логин и пароль")
        in 400..499 -> UserError(ErrorKind.SERVER, "Сервер отклонил запрос ($code)")
        else -> UserError(ErrorKind.SERVER, "Сервер недоступен ($code)")
    }
}
