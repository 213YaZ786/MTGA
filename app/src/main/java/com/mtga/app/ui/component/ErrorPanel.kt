package com.mtga.app.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.mtga.app.core.common.AppError
import com.mtga.app.core.common.ErrorAction
import com.mtga.app.core.common.present

/**
 * The visible half of the error taxonomy: the failure's name and, when there is one, its one line, drawn as an empty
 * state is: no zone around the words, centred on the page, Try again under them, the only thing tapped (the user,
 * 2026-12-02: a zone only for what is tapped). The caller decides the height, as for EmptyZone.
 * Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/ErrorPanel.kt#ErrorPanel
 * MTGA's own action kept: a bot check a person can pass opens it ([onVerify]), "Do the check".
 */
@Composable
fun ErrorPanel(
    error: AppError,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onVerify: ((AppError.ChallengeRequired) -> Unit)? = null
) {
    val presentation = error.present()
    val check = (error as? AppError.ChallengeRequired)?.takeIf { onVerify != null }
    // The activity log is for reporting a problem, kept in Settings; here the one thing to do is try again.
    val retry = when (presentation.action) {
        ErrorAction.RETRY, ErrorAction.OPEN_DIAGNOSTICS, ErrorAction.CHANGE_INSTANCE -> true
        ErrorAction.OPEN_FALLBACK_VIEWER -> check == null
        ErrorAction.NONE -> false
    }
    EmptyZone(
        title = presentation.headline,
        // An empty explanation draws nothing (EmptyZone's message): no blank line, no gap.
        message = presentation.explanation,
        modifier = modifier,
        icon = null,
        actionLabel = when {
            check != null && presentation.action == ErrorAction.OPEN_FALLBACK_VIEWER -> "Do the check"
            retry -> "Try again"
            else -> null
        },
        onAction = when {
            check != null && presentation.action == ErrorAction.OPEN_FALLBACK_VIEWER -> { -> onVerify?.invoke(check); Unit }
            retry -> onRetry
            else -> null
        }
    )
}
