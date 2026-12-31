package chat.stoat.desktop

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.awt.EventQueue
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant

/** Shows notifications the way the computer shows everyone else's. */
interface SystemNotifier {
    /** Replaces the notification that was shown for the same [key]. */
    fun show(key: String, title: String, body: String, onClick: () -> Unit)
}

fun systemNotifier(iconFile: File): SystemNotifier =
    if (System.getProperty("os.name").lowercase().contains("linux")) LinuxNotifier(iconFile) else TrayNotifier()

private fun appPicture(size: Int): BufferedImage =
    appIcon.toAwtImage(Density(1f), LayoutDirection.Ltr, Size(size.toFloat(), size.toFloat())).let { image ->
        BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB).apply {
            createGraphics().run {
                drawImage(image, 0, 0, size, size, null)
                dispose()
            }
        }
    }

@DBusInterfaceName("org.freedesktop.Notifications")
@JvmSuppressWildcards
@Suppress("FunctionName")
internal interface Notifications : DBusInterface {
    fun GetCapabilities(): List<String>

    fun Notify(
        appName: String,
        replaces: UInt32,
        icon: String,
        title: String,
        body: String,
        actions: List<String>,
        hints: Map<String, Variant<*>>,
        timeout: Int,
    ): UInt32

    class ActionInvoked(path: String, val id: UInt32, val action: String) : DBusSignal(path, id, action)
}

private class LinuxNotifier(private val iconFile: File) : SystemNotifier {
    private class Session(val connection: DBusConnection, val service: Notifications, val markup: Boolean)

    private var session: Session? = null
    private val shown = ConcurrentHashMap<String, UInt32>()
    private val clicks = ConcurrentHashMap<UInt32, () -> Unit>()

    // In a Flatpak the desktop can't see our files, but it knows the icon by name
    private val icon by lazy {
        System.getenv("FLATPAK_ID") ?: iconFile.also { ImageIO.write(appPicture(128), "png", it) }.absolutePath
    }

    private fun connect(): Session {
        session?.takeIf { it.connection.isConnected }?.let { return it }
        val connection = DBusConnectionBuilder.forSessionBus().withShared(false).build()
        val service = connection.getRemoteObject(
            "org.freedesktop.Notifications",
            "/org/freedesktop/Notifications",
            Notifications::class.java,
        )
        connection.addSigHandler(Notifications.ActionInvoked::class.java) { clicks[it.id]?.invoke() }
        return Session(connection, service, "body-markup" in service.GetCapabilities()).also { session = it }
    }

    override fun show(key: String, title: String, body: String, onClick: () -> Unit) {
        val session = connect()
        val id = session.service.Notify(
            "Ermine",
            shown[key] ?: UInt32(0),
            icon,
            title,
            if (session.markup) escapeMarkup(body) else body,
            listOf("default", "Open"),
            mapOf(
                "desktop-entry" to Variant("io.github.erminechat.Ermine"),
                "category" to Variant("im.received"),
            ),
            -1,
        )
        shown.put(key, id)?.let { if (it != id) clicks.remove(it) }
        clicks[id] = onClick
    }
}

/** Without this, people could put links and pictures into the notifications of others. */
internal fun escapeMarkup(text: String): String =
    text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

private class TrayNotifier : SystemNotifier {
    @Volatile
    private var onClick: () -> Unit = {}

    private val icon by lazy {
        val tray = SystemTray.getSystemTray()
        TrayIcon(appPicture(tray.trayIconSize.width.coerceAtLeast(16)), "Ermine").also {
            it.isImageAutoSize = true
            it.addActionListener { onClick() }
            tray.add(it)
        }
    }

    override fun show(key: String, title: String, body: String, onClick: () -> Unit) {
        if (!SystemTray.isSupported()) return
        EventQueue.invokeLater {
            this.onClick = onClick
            // Windows cuts longer texts off
            icon.displayMessage(title.take(63), body.take(255), TrayIcon.MessageType.NONE)
        }
    }
}
