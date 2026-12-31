@file:OptIn(InternalComposeUiApi::class)

package chat.stoat.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.PlatformTypefacesLoader
import androidx.compose.ui.text.font.platformTypefacesLoader
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.platform.FontLoadResult

/**
 * Makes all text of this window use the emoji that come with the app, instead of the system's own.
 * Windows and Linux would otherwise draw different ones, and Windows has no flags at all.
 *
 * Compose always asks the system first for what a font lacks, so each font has to name ours next.
 * It has no setting for that, so this swaps the loader that the window and its pop-ups share.
 */
@Composable
fun UseBundledEmoji() {
    val resolver = LocalFontFamilyResolver.current
    remember(resolver) {
        val fonts = resolver.platformTypefacesLoader()
        if (fonts != null && fonts !is LoaderWithEmoji) {
            val adapter = resolver.field("platformFontLoader").get(resolver)
            adapter.field("backend").set(adapter, LoaderWithEmoji(fonts))
        }
    }
}

private fun Any.field(name: String) = javaClass.getDeclaredField(name).apply { isAccessible = true }

private class LoaderWithEmoji(private val fonts: PlatformTypefacesLoader) : PlatformTypefacesLoader by fonts {
    private val emoji = run {
        val data = javaClass.getResourceAsStream("/fonts/NotoColorEmoji.ttf")!!.use { it.readBytes() }
        (fonts.loadBlocking(Font("NotoColorEmoji", data)) as FontLoadResult).aliases
    }

    // Text that was measured without our emoji must not be reused
    override val cacheKey: Any get() = this

    override fun loadBlocking(font: Font) = fonts.loadBlocking(font).withEmoji()

    override suspend fun awaitLoad(font: Font) = fonts.awaitLoad(font).withEmoji()

    override fun loadPlatformTypes(fontFamily: FontFamily, fontWeight: FontWeight, fontStyle: FontStyle) =
        fonts.loadPlatformTypes(fontFamily, fontWeight, fontStyle).withEmoji()

    private fun Any?.withEmoji(): Any = (this as FontLoadResult).let { FontLoadResult(it.typeface, it.aliases + emoji) }
}
