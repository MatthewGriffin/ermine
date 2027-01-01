package chat.stoat.screens.register

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import chat.stoat.core.model.data.STOAT_WEB_APP
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.captcha_needs_browser
import org.jetbrains.compose.resources.stringResource

@Composable
actual fun rememberCaptchaSolver(): CaptchaSolver {
    val explanation = stringResource(Res.string.captcha_needs_browser, STOAT_WEB_APP)
    return remember(explanation) { CaptchaSolver { _, _, onError -> onError(explanation) } }
}
