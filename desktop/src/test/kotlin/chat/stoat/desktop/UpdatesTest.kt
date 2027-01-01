package chat.stoat.desktop

import chat.stoat.update.Release
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class UpdatesTest {
    @Test
    fun recognisesHowItWasInstalled() {
        fun of(windows: Boolean = false, flatpak: Boolean = false, appImage: String? = null, launcher: String = "") =
            Packaging.of(windows, flatpak, appImage, launcher)
        assertEquals(Packaging.Msi, of(windows = true))
        assertEquals(Packaging.Flatpak, of(flatpak = true, launcher = "/app/ermine/bin/Ermine"))
        assertEquals(Packaging.AppImage, of(appImage = "/home/a/Ermine.AppImage", launcher = "/tmp/.mount/bin/Ermine"))
        assertEquals(Packaging.Rpm, of(launcher = "/opt/ermine/bin/Ermine"))
        assertEquals(Packaging.Tar, of(launcher = "/home/a/Ermine/bin/Ermine"))
    }

    @Test
    fun everyKindHasADownload() {
        // As the packaging scripts name them
        val names = listOf("windows-x64.msi", "linux-x64.AppImage", "linux-x64.flatpak", "linux-x64.rpm", "linux-x64.tar.gz")
        val release = Release("v1.0.11", "", names.map { Release.Asset("Ermine-1.0.11-$it", 1, "") })
        Packaging.entries.forEach { kind ->
            assertNotNull(release.assets.singleOrNull { it.name.endsWith(kind.suffix) })
        }
    }

    @Test
    fun flatpakIsInstalledWhereItWasBefore() {
        assertEquals(
            "flatpak install -y --user --reinstall ~/Downloads/a.flatpak",
            flatpakCommand("a.flatpak", "[Instance]\napp-path=/home/a/.local/share/flatpak/app/x"),
        )
        assertEquals(
            "flatpak install -y --system --reinstall ~/Downloads/a.flatpak",
            flatpakCommand("a.flatpak", "[Instance]\napp-path=/var/lib/flatpak/app/x"),
        )
    }
}
