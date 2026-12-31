package chat.stoat.platform

import chat.stoat.api.settings.SettingsCache
import chat.stoat.api.StoatAPIHost
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import chat.stoat.api.settings.LoadedSettings
import chat.stoat.api.settings.SyncedSettings
import chat.stoat.core.designsystem.theme.StoatTheme

@Composable
fun StoatAppTheme(content: @Composable () -> Unit) {
    val synced = SyncedSettings.android
    LaunchedEffect(synced) { SettingsCache.save(StoatAPIHost.storage.kvStorage, synced) }

    StoatTheme(
        requestedTheme = LoadedSettings.themeFor(isSystemInDarkTheme()),
        requestedUserInterfaceFont = LoadedSettings.font,
        colourOverrides = synced.colourOverrides,
        accent = synced.accentColour?.let { Color(it) }
    ) {
        CompositionLocalProvider(
            LocalToaster provides rememberPlatformToaster(),
            LocalUriHandler provides rememberPlatformUriHandler(),
            content = content
        )
    }
}

@Composable
internal expect fun rememberPlatformToaster(): Toaster

/** Must be called inside the theme */
@Composable
internal expect fun rememberPlatformUriHandler(): UriHandler
