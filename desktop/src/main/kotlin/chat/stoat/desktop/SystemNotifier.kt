package chat.stoat.desktop

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.awt.SystemTray
import java.awt.image.BufferedImage
import java.io.File
import java.util.Collections
import javax.imageio.ImageIO
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant

/** Shows notifications the way the computer shows everyone else's. */
internal interface SystemNotifier {
    val showsPictures: Boolean

    /** [button] does the same as [onClick], for desktops that list earlier notifications with one. */
    fun show(title: String, body: String, button: String, picture: NotificationPicture? = null, onClick: () -> Unit)
}

internal fun systemNotifier(iconFile: File): SystemNotifier =
    if (System.getProperty("os.name").lowercase().contains("linux")) LinuxNotifier(iconFile) else TrayNotifier()

internal fun appPicture(size: Int): BufferedImage =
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
    override val showsPictures = true

    private class Session(val connection: DBusConnection, val service: Notifications, val markup: Boolean)

    private var session: Session? = null

    /** What to do for the latest notifications, as all of them can still be in the desktop's list. */
    private val clicks = Collections.synchronizedMap(object : LinkedHashMap<UInt32, () -> Unit>() {
        override fun removeEldestEntry(eldest: Map.Entry<UInt32, () -> Unit>) = size > 200
    })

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

    override fun show(title: String, body: String, button: String, picture: NotificationPicture?, onClick: () -> Unit) {
        val session = connect()
        val id = session.service.Notify(
            "Stoatmeal",
            // Never in place of an earlier one: KDE then takes the button away once it's in the list
            UInt32(0),
            icon,
            title,
            if (session.markup) escapeMarkup(body) else body,
            listOf("default", button),
            buildMap {
                put("desktop-entry", Variant("io.github.erminechat.Ermine"))
                put("category", Variant("im.received"))
                picture?.let { put("image-data", Variant(it, "(iiibiiay)")) }
            },
            -1,
        )
        clicks[id] = onClick
    }
}

/** Without this, people could put links and pictures into the notifications of others. */
internal fun escapeMarkup(text: String): String =
    text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

private class TrayNotifier : SystemNotifier {
    override val showsPictures = false

    override fun show(title: String, body: String, button: String, picture: NotificationPicture?, onClick: () -> Unit) {
        // Windows cuts longer texts off
        if (SystemTray.isSupported()) AwtTray.notify(title.take(63), body.take(255), onClick)
    }
}
