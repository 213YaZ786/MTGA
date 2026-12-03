package com.mtga.app.core.network

import com.mtga.app.core.common.AppError
import com.mtga.app.core.common.PageNotFound
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.statement.HttpResponse
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Turns transport exceptions and HTTP statuses into the named cases in
 * AppError. This is the only place in MTGA that is allowed to look at raw
 * exceptions, everything above it deals in Outcome and AppError.
 */
object ErrorMapper {

    fun fromThrowable(host: String, t: Throwable): AppError = if (t.isTooLarge()) {
        // Over the size cap (ResponseLimit): the server sent too much, as a failing one does.
        AppError.InstanceError(host, 0)
    } else when (t) {
        is UnknownHostException -> AppError.DnsFailure(host)
        is SSLException -> AppError.TlsFailure(host, t.message)
        is HttpRequestTimeoutException -> AppError.Timeout(host, HttpClientFactory.REQUEST_TIMEOUT_MS)
        is SocketTimeoutException -> AppError.Timeout(host, HttpClientFactory.REQUEST_TIMEOUT_MS)
        is ConnectException -> AppError.InstanceError(host, 0)
        else -> AppError.Unknown("${t::class.java.simpleName}: ${t.message}")
    }

    /**
     * Returns null when the response is genuinely usable. A 200 that carries a
     * bot challenge is not usable, so [bodyHint] lets the caller pass the body
     * for inspection.
     */
    fun fromResponse(
        host: String,
        response: HttpResponse,
        bodyHint: String? = null,
        handle: String? = null
    ): AppError? = fromStatus(
        host = host,
        url = response.call.request.url.toString(),
        code = response.status.value,
        retryAfterSeconds = response.headers["Retry-After"]?.toLongOrNull(),
        bodyHint = bodyHint,
        handle = handle
    )

    /**
     * Same classification without a Ktor response, for pages that arrived
     * through the WebView and so have a status and a body but no HttpResponse.
     */
    fun fromStatus(
        host: String,
        url: String,
        code: Int,
        retryAfterSeconds: Long?,
        bodyHint: String? = null,
        handle: String? = null
    ): AppError? {
        if (code == 429) return AppError.RateLimited(host, retryAfterSeconds)

        // Before the status checks, because the WAF answers 403 and Anubis
        // answers 200, and neither means what those codes usually mean.
        if (bodyHint != null) {
            ChallengeDetector.detect(code, bodyHint)?.let { kind ->
                return AppError.ChallengeRequired(host, url, kind, code)
            }
        }

        if (code == 403 || code == 401 || code == 406) return AppError.ClientRefused(host, code)
        // With no [handle] the error names the page, never the host (a host read as a handle reached the title).
        // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/core/network/ErrorMapper.kt#fromStatus
        // not ported: Reddit's 400 and 403 bodies (not found, takedown, private, banned): X's servers answer with a
        // status or a bot check, read above by ChallengeDetector.
        if (code == 404 || code == 410) return handle?.let { AppError.AccountNotFound(it) } ?: PageNotFound(host)
        if (code >= 500) return AppError.InstanceError(host, code)
        if (code >= 400) return AppError.ClientRefused(host, code)
        return null
    }
}
