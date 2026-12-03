package com.mtga.app.core.common

/**
 * Turns an AppError into something a human reads, plus the action that
 * actually helps. Kept out of the UI so it can be unit tested and localised.
 * The explanation is one short fact, or empty when the headline says it all (then nothing is drawn for it).
 * Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/core/common/ErrorMessages.kt#present
 * MTGA keeps its own actions (a server change, a check a person can pass) and its own cases (a bot check, no server,
 * a post link without its author, a gated feed, every source off); every server is named X, never by its host.
 */
data class ErrorPresentation(
    val headline: String,
    val explanation: String,
    val action: ErrorAction
)

enum class ErrorAction { RETRY, OPEN_DIAGNOSTICS, CHANGE_INSTANCE, OPEN_FALLBACK_VIEWER, NONE }

/**
 * AppError's AccountNotFound for a call made with no handle: the page is named, never the host. A subtype of the
 * sealed AppError, declared beside its words (same package and module).
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/core/common/AppError.kt#AccountNotFound
 * not ported: PageUnavailable (Reddit's banned, private and closed bodies; X sends no such body to a call without a
 * handle, HtmlSource names the account itself)
 */
data class PageNotFound(val host: String) : AppError {
    override val blame = Blame.UPSTREAM
    override val retryable = false
}

fun AppError.present(): ErrorPresentation = when (this) {
    AppError.Offline -> ErrorPresentation(
        headline = "You are offline",
        explanation = "",
        action = ErrorAction.RETRY
    )

    is AppError.DnsFailure -> ErrorPresentation(
        headline = "Can't reach X",
        explanation = "",
        action = ErrorAction.CHANGE_INSTANCE
    )

    // No status code, host, number of seconds, exception text or pointer to the activity log in what a reader sees
    // (the user, 2026-12-02): the headline alone, or a line only when it is something the reader can do.
    is AppError.TlsFailure -> ErrorPresentation(
        headline = "The connection is not secure",
        explanation = "",
        action = ErrorAction.OPEN_DIAGNOSTICS
    )

    is AppError.Timeout -> ErrorPresentation(
        headline = "X is slow to answer",
        explanation = "",
        action = ErrorAction.RETRY
    )

    is AppError.ClientRefused -> ErrorPresentation(
        headline = if (status == 200) "X's page couldn't be read" else "X refused the request",
        explanation = "",
        action = ErrorAction.CHANGE_INSTANCE
    )

    is AppError.ChallengeRequired -> when (kind) {
        ChallengeKind.WAF_BLOCK -> ErrorPresentation(
            headline = "X is blocking guests",
            explanation = "",
            action = ErrorAction.CHANGE_INSTANCE
        )
        else -> ErrorPresentation(
            headline = "X asks for a quick check",
            explanation = "",
            action = ErrorAction.OPEN_FALLBACK_VIEWER
        )
    }

    is AppError.RateLimited -> ErrorPresentation(
        headline = "Asked to slow down",
        explanation = "",
        action = ErrorAction.RETRY
    )

    is AppError.InstanceError -> ErrorPresentation(
        headline = "X is having trouble",
        explanation = "",
        action = ErrorAction.RETRY
    )

    is AppError.NoHealthyInstance -> ErrorPresentation(
        headline = "X is blocking guests",
        explanation = "",
        action = ErrorAction.OPEN_DIAGNOSTICS
    )

    is AppError.AccountNotFound -> ErrorPresentation(
        headline = "@$handle doesn't exist",
        explanation = "Check its spelling",
        action = ErrorAction.NONE
    )

    // A reason is X's own tombstone text, kept as one line: no final period.
    is AppError.AccountUnavailable -> ErrorPresentation(
        headline = "Can't show @$handle",
        explanation = reason?.trim()?.trimEnd('.') ?: "Private or suspended",
        action = ErrorAction.NONE
    )

    is PageNotFound -> ErrorPresentation(
        headline = "This page can't be found",
        explanation = "",
        action = ErrorAction.NONE
    )

    is AppError.PostUnavailable -> ErrorPresentation(
        headline = "This post can't be shown",
        explanation = reason?.trim()?.trimEnd('.') ?: "Deleted, private or suspended",
        action = ErrorAction.NONE
    )

    is AppError.AuthorUnknown -> ErrorPresentation(
        headline = "This link doesn't name the author",
        explanation = if (askedX) "" else "Turn on X or FxTwitter in Sources",
        action = if (askedX) ErrorAction.RETRY else ErrorAction.NONE
    )

    is AppError.ParseFailure -> ErrorPresentation(
        headline = "X's page couldn't be read",
        explanation = "",
        action = ErrorAction.OPEN_DIAGNOSTICS
    )

    is AppError.FeedGated -> ErrorPresentation(
        headline = "X limits this feed",
        explanation = "",
        action = ErrorAction.NONE
    )

    AppError.SourcesOff -> ErrorPresentation(
        headline = "Every source is off",
        explanation = "Turn one on in Sources",
        action = ErrorAction.NONE
    )

    is AppError.StorageFailure -> ErrorPresentation(
        headline = "Saved posts couldn't be used",
        explanation = "Check the phone's free space",
        action = ErrorAction.RETRY
    )

    is AppError.Unknown -> ErrorPresentation(
        headline = "Something unexpected happened",
        explanation = "",
        action = ErrorAction.OPEN_DIAGNOSTICS
    )
}
