package chat.stoat.desktop

import chat.stoat.screens.about.AboutLibraries
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LicencesTest {
    @Test
    fun `everything the app comes with is credited, with its licence`() {
        // Read the same way as on the licences page
        val all = Json.decodeFromString(
            AboutLibraries.serializer(),
            runBlocking { DesktopAttributionSource().librariesJson() },
        )
        val names = all.libraries.map { it.name }
        assertTrue(names.size > 100)
        assertTrue(names.toString(), names.containsAll(listOf("JetBrains Runtime", "LiveKit", "FFmpeg", "Noto Color Emoji")))
        val missing = all.libraries.filter { library ->
            library.licenses.isEmpty() || library.licenses.any { all.licenses[it]?.content.isNullOrBlank() }
        }
        assertEquals(emptyList<String>(), missing.map { it.uniqueId })
    }
}
