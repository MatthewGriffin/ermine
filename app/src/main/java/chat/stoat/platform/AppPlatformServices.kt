package chat.stoat.platform

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import chat.stoat.activities.InviteActivity
import com.chuckerteam.chucker.api.Chucker
import io.sentry.Sentry

class SentryErrorReporter : ErrorReporter {
    override fun capture(error: Throwable) {
        Sentry.captureException(error)
    }
}

class AppInviteLinks : InviteLinks {
    @Composable
    override fun rememberOpener(): (String) -> Unit {
        val context = LocalContext.current
        return remember(context) {
            { inviteUrl ->
                context.startActivity(
                    Intent(context, InviteActivity::class.java)
                        .setAction(Intent.ACTION_VIEW)
                        .setData(inviteUrl.toUri())
                )
            }
        }
    }
}

class ChuckerDebugTools : DebugTools {
    @Composable
    override fun rememberNetworkInspectorOpener(): () -> Unit {
        val context = LocalContext.current
        return remember(context) {
            { context.startActivity(Chucker.getLaunchIntent(context)) }
        }
    }
}
