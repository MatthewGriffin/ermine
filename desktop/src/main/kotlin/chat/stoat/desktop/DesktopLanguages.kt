package chat.stoat.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import chat.stoat.persistence.KVStorage
import chat.stoat.platform.AppLanguage
import chat.stoat.platform.AppLanguages
import java.awt.ComponentOrientation
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val LANGUAGE_KEY = "language"

/** Texts and dates follow Java's default locale, so that's what is changed. */
class DesktopLanguages(private val kvStorage: KVStorage) : AppLanguages {
    private val system = Locale.getDefault()
    private var chosen by mutableStateOf<String?>(null)

    suspend fun restore() = apply(kvStorage.get(LANGUAGE_KEY))

    override fun supported(): List<AppLanguage> = translations().map { locale ->
        AppLanguage(
            tag = locale.toLanguageTag(),
            name = locale.displayLanguage,
            nativeName = locale.getDisplayLanguage(locale),
            region = locale.displayCountry.takeIf { it.isNotEmpty() },
        )
    }

    override fun currentTag(): String? = chosen

    override fun select(tag: String?) {
        apply(tag)
        CoroutineScope(Dispatchers.IO).launch {
            if (tag == null) kvStorage.remove(LANGUAGE_KEY) else kvStorage.set(LANGUAGE_KEY, tag)
        }
    }

    private fun apply(tag: String?) {
        Locale.setDefault(tag?.let(Locale::forLanguageTag) ?: system)
        chosen = tag
    }

    @Composable
    fun Provide(content: @Composable () -> Unit) {
        // Everything below is drawn again when this changes, which makes it look up its texts again
        CompositionLocalProvider(LocalLanguage provides chosen, content = content)
    }

    /** For languages that are written from right to left. */
    @Composable
    fun ProvideDirection(content: @Composable () -> Unit) {
        LocalLanguage.current
        val leftToRight = ComponentOrientation.getOrientation(Locale.getDefault()).isLeftToRight
        CompositionLocalProvider(
            LocalLayoutDirection provides if (leftToRight) LayoutDirection.Ltr else LayoutDirection.Rtl,
            content = content,
        )
    }
}

private val LocalLanguage = staticCompositionLocalOf<String?> { null }

/** The build lists the folders with translations, see build.gradle.kts. */
internal fun translations(): List<Locale> =
    DesktopLanguages::class.java.getResource("/languages.txt")!!.readText().lines()
        .map { Locale.forLanguageTag(it) }
        .filter { it.language.isNotEmpty() }
        .distinctBy { it.toLanguageTag() }
