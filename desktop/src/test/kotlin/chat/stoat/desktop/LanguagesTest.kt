package chat.stoat.desktop

import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.settings_language
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.getString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagesTest {
    @Test
    fun `every translation can be chosen`() {
        val tags = translations().map { it.toLanguageTag() }
        assertTrue(tags.toString(), tags.containsAll(listOf("en-GB", "de", "fr", "pt-BR", "es-419", "zh-CN", "ar")))
    }

    @Test
    fun `texts follow the chosen language`() = runBlocking {
        val before = Locale.getDefault()
        try {
            val texts = listOf("en-GB", "de", "fr").map {
                Locale.setDefault(Locale.forLanguageTag(it))
                getString(Res.string.settings_language)
            }
            assertEquals(texts.toString(), 3, texts.toSet().size)
        } finally {
            Locale.setDefault(before)
        }
    }
}
