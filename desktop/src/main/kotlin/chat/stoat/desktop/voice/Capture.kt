package chat.stoat.desktop.voice

import java.util.concurrent.atomic.AtomicBoolean

/** What the call server accepts. Larger screens are made smaller. */
internal const val MAX_WIDTH = 1920
internal const val MAX_HEIGHT = 1080
internal const val FRAMES_PER_SECOND = 30

/** Takes pictures as they're made: BGRA at an address that's only good during the call. */
internal fun interface PictureTaker {
    fun take(address: Long, width: Int, height: Int)
}

/** Why there's nothing to send. */
internal class CaptureFailed(val reason: Reason, details: String? = null) : Exception(details ?: reason.name) {
    enum class Reason { CANCELLED, MISSING_PARTS, NOT_ALLOWED, NO_CAMERA, OTHER }
}

/** A screen or camera. Nothing is looked at before [run]. */
internal abstract class Capture {
    private val stopped = AtomicBoolean()
    protected val isStopped get() = stopped.get()

    /**
     * Sends pictures to [taker] until [stop], or until the system ends it, on the thread that calls it.
     * Throws [CaptureFailed] if it can't.
     */
    abstract fun run(taker: PictureTaker)

    fun stop() = stopped.set(true)
}

/** Something that can be shared without the system's own question, for a menu. */
internal data class CaptureChoice(val name: String, val width: Int, val height: Int, val capture: () -> Capture)

internal object Captures {
    private val isWindows = System.getProperty("os.name").startsWith("Windows")
    private val isWayland = System.getenv("WAYLAND_DISPLAY") != null || System.getenv("XDG_SESSION_TYPE") == "wayland"

    /** The system asks which screen or window to share. Null if it has no such question; see [screens]. */
    fun askForScreen(): Capture? = if (isWindows || (!isWayland && !Portal.canShareScreens())) null else PortalCapture(isCamera = false)

    /** For systems that don't ask. */
    fun screens(): List<CaptureChoice> = if (isWindows) WindowsScreens.list() else X11Screens.list()

    /** Only for Windows. On Linux the system has one camera, chosen in its settings. */
    fun cameras(): List<String> = if (isWindows) GrabberCapture.windowsCameras() else emptyList()

    fun camera(name: String?): Capture = when {
        !isWindows -> PortalCapture(isCamera = true)
        else -> GrabberCapture("dshow", "video=" + (name ?: cameras().firstOrNull() ?: throw CaptureFailed(CaptureFailed.Reason.NO_CAMERA)))
    }
}
