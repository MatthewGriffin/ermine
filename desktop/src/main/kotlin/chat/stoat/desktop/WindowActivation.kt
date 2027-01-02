package chat.stoat.desktop

import androidx.compose.ui.awt.ComposeWindow
import co.touchlab.kermit.Logger
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer

/** Brings this window in front of other apps, and has what's typed go to it. Only for when someone asked for that. */
internal fun ComposeWindow.activate() {
    toFront()
    // The window itself would keep what's typed from the message box
    (mostRecentFocusOwner ?: this).requestFocus()
    if (System.getProperty("os.name").lowercase().contains("linux")) {
        runCatching { X11Activation.activate(windowHandle) }
            .onFailure { Logger.withTag("Window").w("Couldn't activate the window", it) }
    }
}

/** On Linux, Java only raises a window, and what's typed still goes to the app that was used before. */
private object X11Activation {
    @Suppress("FunctionName")
    private interface X11 : Library {
        fun XOpenDisplay(name: String?): Pointer?
        fun XDefaultRootWindow(display: Pointer): NativeLong
        fun XInternAtom(display: Pointer, name: String, onlyIfExists: Boolean): NativeLong
        fun XSendEvent(display: Pointer, window: NativeLong, propagate: Boolean, mask: NativeLong, event: Pointer): Int
        fun XCloseDisplay(display: Pointer): Int
    }

    private val x11 by lazy { Native.load("libX11.so.6", X11::class.java) }

    fun activate(window: Long) {
        val display = x11.XOpenDisplay(null) ?: return
        try {
            // An XClientMessageEvent, on 64 bit systems
            val event = Memory(192).apply {
                clear()
                setInt(0, CLIENT_MESSAGE)
                setLong(32, window)
                setLong(40, x11.XInternAtom(display, "_NET_ACTIVE_WINDOW", false).toLong())
                setInt(48, 32)
                setLong(56, ASKED_BY_USER)
            }
            x11.XSendEvent(display, x11.XDefaultRootWindow(display), false, NativeLong(TO_WINDOW_MANAGER), event)
        } finally {
            // Also sends it
            x11.XCloseDisplay(display)
        }
    }

    private const val CLIENT_MESSAGE = 33

    /** What taskbars say. Window managers may ignore apps that come to the front by themselves. */
    private const val ASKED_BY_USER = 2L
    private const val TO_WINDOW_MANAGER = (1L shl 20) or (1L shl 19)
}
