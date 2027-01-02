package chat.stoat.desktop

import java.io.File

/** Runs in place of the app while the build makes its startup cache, see build.gradle.kts. */
fun main() = Unit

/** The date that build.gradle.kts gives the app's libraries on Windows. */
internal const val WINDOWS_LIBRARY_DATE = 1_577_880_000_000

/**
 * Gives the libraries in [folder] their date back. The Windows installer shifts it by the time zone,
 * and Java only uses the startup cache if it's right. The next start is a fast one then.
 */
internal fun restoreLibraryDates(folder: File) {
    folder.listFiles { file -> file.extension == "jar" }.orEmpty()
        .filter { it.lastModified() != WINDOWS_LIBRARY_DATE }
        .forEach { it.setLastModified(WINDOWS_LIBRARY_DATE) }
}
