package chat.stoat.desktop

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SystemColourTest {
    @Test
    fun readsTheColourFromTheRegistry() {
        val answer = "\r\nHKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\DWM\r\n    AccentColor    REG_DWORD    0xffd47800\r\n"
        assertEquals(Color(0xff0078d4), windowsColour(answer))
        assertNull(windowsColour("ERROR: The system was unable to find the specified registry key or value."))
    }
}
