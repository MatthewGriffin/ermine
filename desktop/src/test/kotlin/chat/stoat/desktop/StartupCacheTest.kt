package chat.stoat.desktop

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class StartupCacheTest {
    @Test
    fun librariesGetTheirDateBack() {
        val folder = createTempDirectory().toFile()
        try {
            val shifted = File(folder, "a.jar").apply { createNewFile(); setLastModified(WINDOWS_LIBRARY_DATE - 9 * 3_600_000) }
            val right = File(folder, "b.jar").apply { createNewFile(); setLastModified(WINDOWS_LIBRARY_DATE) }
            val other = File(folder, "Stoatmeal.cfg").apply { createNewFile(); setLastModified(5_000) }
            restoreLibraryDates(folder)
            assertEquals(listOf(WINDOWS_LIBRARY_DATE, WINDOWS_LIBRARY_DATE, 5_000), listOf(shifted, right, other).map { it.lastModified() })
        } finally {
            folder.deleteRecursively()
        }
        restoreLibraryDates(File(folder, "missing"))
    }
}
