package chat.stoat.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReloadTest {
    private fun moved(from: WindowState) = WindowState(size = DpSize(900.dp, 700.dp)).also { restoreWindow(describeWindow(from), it) }

    @Test
    fun `the window stays where it was`() {
        val window = moved(WindowState(position = WindowPosition((-20).dp, 35.5.dp), size = DpSize(1000.dp, 640.dp)))
        assertEquals(WindowPosition((-20).dp, 35.5.dp), window.position)
        assertEquals(DpSize(1000.dp, 640.dp), window.size)
        assertEquals(WindowPlacement.Floating, window.placement)
        assertEquals(WindowPlacement.Maximized, moved(WindowState(WindowPlacement.Maximized)).placement)
    }

    @Test
    fun `an unknown place or nonsense changes nothing`() {
        val size = DpSize(900.dp, 700.dp)
        for (text in listOf("", "1,2", "NaN,NaN,NaN,NaN", "a,b,c,d")) {
            val window = WindowState(size = size).also { restoreWindow(text, it) }
            assertEquals(text, size, window.size)
            assertEquals(text, WindowPosition.PlatformDefault, window.position)
        }
    }

    @Test
    fun `each package opens what is installed now`() {
        fun command(flatpak: Boolean = false, appImage: String? = null, launcher: String? = "/opt/stoatmeal/bin/Stoatmeal") =
            reloadCommand(flatpak, appImage, launcher, "1,2,3,4")
        assertEquals(
            listOf("flatpak-spawn", "--latest-version", "--env=STOATMEAL_RELOADED_WINDOW=1,2,3,4", "stoatmeal"),
            command(flatpak = true),
        )
        assertEquals(listOf("/home/a/Stoatmeal.AppImage"), command(appImage = "/home/a/Stoatmeal.AppImage", launcher = "/tmp/.mount/bin/Stoatmeal"))
        assertEquals(listOf("/opt/stoatmeal/bin/Stoatmeal"), command())
        assertNull(command(launcher = null))
    }
}
