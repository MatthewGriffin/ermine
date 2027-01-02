package chat.stoat.desktop

import co.touchlab.kermit.Logger
import java.awt.Color
import java.awt.EventQueue
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.Taskbar
import java.awt.Window
import java.awt.font.TextAttribute
import java.awt.geom.Ellipse2D
import java.awt.image.BufferedImage
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.Variant

private val onLinux = System.getProperty("os.name").lowercase().contains("linux")

/** Stands for unread messages that are neither mentions nor direct ones, which get a dot without a number. */
internal const val ONLY_UNREAD = -1

/** The app's picture, with how many messages wait in the corner. */
internal fun appPicture(size: Int, count: Int): BufferedImage {
    val picture = appPicture(size)
    if (count == 0) return picture
    val share = if (count == ONLY_UNREAD) 0.4 else 0.66
    val side = (size * share).toInt().coerceAtLeast(if (count == ONLY_UNREAD) 7 else 12).coerceAtMost(size)
    return BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB).apply {
        createGraphics().apply {
            drawImage(picture, 0, 0, null)
            drawImage(countPicture(side, count), size - side, size - side, null)
            dispose()
        }
    }
}

/** A red circle with [count] in it. There's no room for more than two characters. */
internal fun countPicture(size: Int, count: Int): BufferedImage {
    val picture = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
    val graphics: Graphics2D = picture.createGraphics()
    graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    graphics.color = Color(0xD32F2F)
    graphics.fill(Ellipse2D.Double(0.0, 0.0, size.toDouble(), size.toDouble()))
    if (count == ONLY_UNREAD) return picture.also { graphics.dispose() }
    val text = if (count > 9) "9+" else count.toString()
    val font = Font(Font.SANS_SERIF, Font.BOLD, 1)
        .deriveFont(mapOf(TextAttribute.WEIGHT to TextAttribute.WEIGHT_BOLD))
        .deriveFont(size * if (text.length > 1) 0.62f else 0.8f)
    // By its shape and not its line, which has room for letters with tails
    val shape = font.createGlyphVector(graphics.fontRenderContext, text).outline
    val bounds = shape.bounds2D
    graphics.color = Color.WHITE
    graphics.translate((size - bounds.width) / 2 - bounds.x, (size - bounds.height) / 2 - bounds.y)
    graphics.fill(shape)
    graphics.dispose()
    return picture
}

/** Windows stretches what it gets, so the dot needs empty space around it. */
private fun badge(count: Int): BufferedImage {
    if (count != ONLY_UNREAD) return countPicture(32, count)
    return BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB).apply {
        createGraphics().apply { drawImage(countPicture(18, count), 14, 14, null); dispose() }
    }
}

/** The number on the app's icon in the taskbar. */
internal class TaskbarCount {
    private var connection: DBusConnection? = null

    /** KDE's taskbar and docks such as Ubuntu's listen for this. Others ignore it. */
    @Synchronized
    fun show(count: Int) {
        if (!onLinux || (count == 0 && connection == null)) return
        try {
            val bus = connection
                ?: DBusConnectionBuilder.forSessionBus().withShared(false).build().also { connection = it }
            bus.sendMessage(
                LauncherEntry.Update(
                    "/io/github/erminechat/Ermine",
                    "application://io.github.erminechat.Ermine.desktop",
                    mapOf("count" to Variant(count.toLong()), "count-visible" to Variant(count > 0)),
                )
            )
        } catch (e: Exception) {
            Logger.withTag("TaskbarCount").w("No number on the icon", e)
        }
    }

    /** Windows puts a small picture on the icon, which goes away whenever the window is hidden. */
    fun showOn(window: Window, count: Int) = EventQueue.invokeLater {
        try {
            if (!Taskbar.isTaskbarSupported()) return@invokeLater
            val taskbar = Taskbar.getTaskbar()
            if (!taskbar.isSupported(Taskbar.Feature.ICON_BADGE_IMAGE_WINDOW)) return@invokeLater
            taskbar.setWindowIconBadge(window, if (count != 0) badge(count) else null)
        } catch (e: Exception) {
            Logger.withTag("TaskbarCount").w("No number on the icon", e)
        }
    }

    @Synchronized
    fun remove() {
        show(0)
        connection?.disconnect()
        connection = null
    }
}

@DBusInterfaceName("com.canonical.Unity.LauncherEntry")
internal interface LauncherEntry : DBusInterface {
    @JvmSuppressWildcards
    class Update(path: String, val app: String, val properties: Map<String, Variant<*>>) :
        DBusSignal(path, app, properties)
}
