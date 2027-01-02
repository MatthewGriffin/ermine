package chat.stoat.desktop

import co.touchlab.kermit.Logger
import java.awt.EventQueue
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.Tuple
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant

/** What the icon next to the clock does. */
class TrayActions(val openLabel: String, val quitLabel: String, val open: () -> Unit, val quit: () -> Unit)

/** The icon next to the clock. */
interface Tray {
    /** Whether people can see the icon right now. Without it, a hidden window would be lost. */
    fun isVisible(): Boolean

    /** How many messages wait. */
    fun setCount(count: Int)
    fun remove()
}

fun showTray(actions: TrayActions): Tray? = try {
    if (System.getProperty("os.name").lowercase().contains("linux")) LinuxTray(actions)
    else if (SystemTray.isSupported()) AwtTray.also { it.show(actions) } else null
} catch (e: Exception) {
    Logger.withTag("Tray").w("No icon next to the clock", e)
    null
}

/** For Windows, where notifications come from this icon too. */
internal object AwtTray : Tray {
    /** What a click on the newest notification does. */
    @Volatile
    private var onNotificationClick: (() -> Unit)? = null

    private val icon by lazy {
        val tray = SystemTray.getSystemTray()
        TrayIcon(appPicture(tray.trayIconSize.width.coerceAtLeast(16)), "Stoatmeal").also {
            it.isImageAutoSize = true
            it.addActionListener {
                onNotificationClick?.invoke()
                onNotificationClick = null
            }
            tray.add(it)
        }
    }

    fun show(actions: TrayActions) = EventQueue.invokeLater {
        icon.popupMenu = PopupMenu().apply {
            add(MenuItem(actions.openLabel).apply { addActionListener { actions.open() } })
            addSeparator()
            add(MenuItem(actions.quitLabel).apply { addActionListener { actions.quit() } })
        }
        icon.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(event: MouseEvent) {
                if (event.button == MouseEvent.BUTTON1) actions.open()
            }
        })
    }

    fun notify(title: String, body: String, onClick: () -> Unit) = EventQueue.invokeLater {
        onNotificationClick = onClick
        icon.displayMessage(title, body, TrayIcon.MessageType.NONE)
    }

    override fun setCount(count: Int) = EventQueue.invokeLater {
        icon.image = appPicture(SystemTray.getSystemTray().trayIconSize.width.coerceAtLeast(16), count)
        icon.toolTip = if (count > 0) "Stoatmeal ($count)" else "Stoatmeal"
    }

    override fun isVisible() = icon in SystemTray.getSystemTray().trayIcons

    override fun remove() = SystemTray.getSystemTray().remove(icon)
}

private const val WATCHER = "org.kde.StatusNotifierWatcher"
private const val ITEM = "org.kde.StatusNotifierItem"
private const val MENU = "com.canonical.dbusmenu"
private const val ITEM_PATH = "/StatusNotifierItem"
private const val MENU_PATH = "/MenuBar"
private const val OPEN = 1
private const val SEPARATOR = 2
private const val QUIT = 3

/**
 * The StatusNotifierItem of Linux desktops. Java's own icon only works the old way, which looks broken
 * on a scaled screen. GNOME shows neither without an extension.
 */
@JvmSuppressWildcards
@Suppress("FunctionName")
internal class LinuxTray(private val actions: TrayActions) : Tray {
    private val connection: DBusConnection = DBusConnectionBuilder.forSessionBus().withShared(false).build()
    private val item = Item()
    private val labels = mapOf(OPEN to actions.openLabel, QUIT to actions.quitLabel)

    init {
        try {
            connection.exportObject(ITEM_PATH, item)
            connection.exportObject(MENU_PATH, Menu())
            // The desktop's panel may start after us, or again after a crash
            connection.addSigHandler(DBus.NameOwnerChanged::class.java) {
                if (it.name == WATCHER && it.newOwner.isNotEmpty()) runCatching { register() }
            }
            runCatching { register() }
        } catch (e: Exception) {
            connection.disconnect()
            throw e
        }
    }

    private fun register() =
        connection.getRemoteObject(WATCHER, "/StatusNotifierWatcher", Watcher::class.java)
            .RegisterStatusNotifierItem(ITEM_PATH)

    override fun isVisible(): Boolean = try {
        val properties = connection.getRemoteObject(WATCHER, "/StatusNotifierWatcher", Properties::class.java)
        val isShown: Any = properties.Get(WATCHER, "IsStatusNotifierHostRegistered")
        val items: Any = properties.Get(WATCHER, "RegisteredStatusNotifierItems")
        val ours = "${connection.uniqueName}$ITEM_PATH"
        val all = (items.value() as? List<*>) ?: (items.value() as? Array<*>)?.toList().orEmpty()
        isShown.value() == true && all.any { it.toString().startsWith(connection.uniqueName) || it == ours }
    } catch (e: Exception) {
        Logger.withTag("Tray").w("Can't ask whether the icon is shown", e)
        false
    }

    override fun setCount(count: Int) {
        if (count == item.count) return
        item.count = count
        try {
            connection.sendMessage(StatusNotifierItem.NewIcon(ITEM_PATH))
            connection.sendMessage(StatusNotifierItem.NewToolTip(ITEM_PATH))
        } catch (e: Exception) {
            Logger.withTag("Tray").w("Can't change the icon", e)
        }
    }

    private fun Any.value(): Any? = if (this is Variant<*>) value else this

    override fun remove() = connection.disconnect()

    private inner class Item : StatusNotifierItem, Properties {
        @Volatile
        var count = 0

        private val all: Map<String, Variant<*>> get() = mapOf(
            "Category" to Variant("Communications"),
            "Id" to Variant("io.github.erminechat.Ermine"),
            "Title" to Variant("Stoatmeal"),
            "Status" to Variant("Active"),
            "WindowId" to Variant(0),
            // In a Flatpak the desktop knows the icon by name, but not the one with a number
            "IconName" to Variant(if (count != 0) "" else System.getenv("FLATPAK_ID").orEmpty()),
            "IconPixmap" to Variant(listOf(22, 32, 48, 64).map { pixmap(it, count) }, "a(iiay)"),
            "OverlayIconName" to Variant(""),
            "AttentionIconName" to Variant(""),
            "ToolTip" to Variant(ToolTip("", emptyList(), if (count > 0) "Stoatmeal ($count)" else "Stoatmeal", ""), "(sa(iiay)ss)"),
            "ItemIsMenu" to Variant(false),
            "Menu" to Variant(DBusPath(MENU_PATH)),
        )

        override fun Activate(x: Int, y: Int) = EventQueue.invokeLater { actions.open() }
        override fun SecondaryActivate(x: Int, y: Int) = EventQueue.invokeLater { actions.open() }
        override fun ContextMenu(x: Int, y: Int) = Unit
        override fun Scroll(delta: Int, orientation: String) = Unit

        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(type: String, name: String): A = all.getValue(name) as A
        override fun <A : Any?> Set(type: String, name: String, value: A) = Unit
        override fun GetAll(type: String): Map<String, Variant<*>> = all
        override fun getObjectPath() = ITEM_PATH
    }

    private inner class Menu : DBusMenu, Properties {
        private val all = mapOf<String, Variant<*>>(
            "Version" to Variant(UInt32(3)),
            "TextDirection" to Variant("ltr"),
            "Status" to Variant("normal"),
            "IconThemePath" to Variant(emptyList<String>(), "as"),
        )

        private fun properties(id: Int): Map<String, Variant<*>> = when (id) {
            0 -> mapOf("children-display" to Variant("submenu"))
            SEPARATOR -> mapOf("type" to Variant("separator"))
            else -> mapOf("label" to Variant(labels[id].orEmpty().replace("_", "__")))
        }

        private fun layout(id: Int): Layout = Layout(
            id,
            properties(id),
            if (id != 0) emptyList()
            else listOf(OPEN, SEPARATOR, QUIT).map { Variant(layout(it), "(ia{sv}av)") },
        )

        override fun GetLayout(parentId: Int, depth: Int, names: List<String>) =
            Two(UInt32(1), layout(parentId))

        override fun GetGroupProperties(ids: List<Int>, names: List<String>) =
            ids.ifEmpty { listOf(0, OPEN, SEPARATOR, QUIT) }.map { ItemProperties(it, properties(it)) }

        override fun GetProperty(id: Int, name: String): Variant<*> = properties(id)[name] ?: Variant("")

        override fun Event(id: Int, event: String, data: Variant<*>, time: UInt32) {
            if (event != "clicked") return
            EventQueue.invokeLater { if (id == OPEN) actions.open() else if (id == QUIT) actions.quit() }
        }

        override fun EventGroup(events: List<MenuEvent>): List<Int> {
            events.forEach { Event(it.id, it.event, it.data, it.time) }
            return emptyList()
        }

        override fun AboutToShow(id: Int) = false
        override fun AboutToShowGroup(ids: List<Int>) = Two(emptyList<Int>(), emptyList<Int>())

        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(type: String, name: String): A = all.getValue(name) as A
        override fun <A : Any?> Set(type: String, name: String, value: A) = Unit
        override fun GetAll(type: String): Map<String, Variant<*>> = all
        override fun getObjectPath() = MENU_PATH
    }
}

/** The app's picture, as the bytes of ARGB pixels. */
private fun pixmap(size: Int, count: Int): Pixmap {
    val pixels = appPicture(size, count).getRGB(0, 0, size, size, null, 0, size)
    return Pixmap(size, size, ByteArray(size * size * 4) { (pixels[it / 4] ushr (24 - it % 4 * 8)).toByte() })
}

internal class Pixmap(
    @field:Position(0) val width: Int,
    @field:Position(1) val height: Int,
    @field:Position(2) val pixels: ByteArray,
) : Struct()

@JvmSuppressWildcards
internal class ToolTip(
    @field:Position(0) val icon: String,
    @field:Position(1) val pictures: List<Pixmap>,
    @field:Position(2) val title: String,
    @field:Position(3) val text: String,
) : Struct()

@JvmSuppressWildcards
internal class Layout(
    @field:Position(0) val id: Int,
    @field:Position(1) val properties: Map<String, Variant<*>>,
    @field:Position(2) val children: List<Variant<*>>,
) : Struct()

/** Two answers at once. The library only finds their types out if they're parameters. */
internal class Two<A, B>(@field:Position(0) val first: A, @field:Position(1) val second: B) : Tuple()

@JvmSuppressWildcards
internal class ItemProperties(
    @field:Position(0) val id: Int,
    @field:Position(1) val properties: Map<String, Variant<*>>,
) : Struct()

@JvmSuppressWildcards
internal class MenuEvent(
    @field:Position(0) val id: Int,
    @field:Position(1) val event: String,
    @field:Position(2) val data: Variant<*>,
    @field:Position(3) val time: UInt32,
) : Struct()

@DBusInterfaceName(WATCHER)
@Suppress("FunctionName")
internal interface Watcher : DBusInterface {
    fun RegisterStatusNotifierItem(service: String)
}

@DBusInterfaceName(ITEM)
@Suppress("FunctionName")
internal interface StatusNotifierItem : DBusInterface {
    fun Activate(x: Int, y: Int)
    fun SecondaryActivate(x: Int, y: Int)
    fun ContextMenu(x: Int, y: Int)
    fun Scroll(delta: Int, orientation: String)

    class NewIcon(path: String) : DBusSignal(path)
    class NewToolTip(path: String) : DBusSignal(path)
}

@DBusInterfaceName(MENU)
@JvmSuppressWildcards
@Suppress("FunctionName")
internal interface DBusMenu : DBusInterface {
    fun GetLayout(parentId: Int, depth: Int, names: List<String>): Two<UInt32, Layout>
    fun GetGroupProperties(ids: List<Int>, names: List<String>): List<ItemProperties>
    fun GetProperty(id: Int, name: String): Variant<*>
    fun Event(id: Int, event: String, data: Variant<*>, time: UInt32)
    fun EventGroup(events: List<MenuEvent>): List<Int>
    fun AboutToShow(id: Int): Boolean
    fun AboutToShowGroup(ids: List<Int>): Two<List<Int>, List<Int>>
}
