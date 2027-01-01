package chat.stoat.composables.chat

import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.types.Variant
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.SystemFlavorMap
import java.awt.datatransfer.Transferable
import java.io.File
import java.io.InputStream

private const val PORTAL_TYPE = "application/vnd.portal.filetransfer"

/** What a file manager gives apps in a sandbox, which can't open the files by their paths. */
private val portalFlavor: DataFlavor? by lazy {
    if (!File("/.flatpak-info").exists()) return@lazy null
    DataFlavor("$PORTAL_TYPE;class=java.io.InputStream").also {
        (SystemFlavorMap.getDefaultFlavorMap() as SystemFlavorMap).addFlavorForUnencodedNative(PORTAL_TYPE, it)
    }
}

/** Has to happen before the first files arrive, or they're missing what a sandbox needs. */
internal fun prepareForFiles() {
    portalFlavor
}

internal fun Transferable.hasFiles(): Boolean =
    isDataFlavorSupported(DataFlavor.javaFileListFlavor) || portalFlavor?.let(::isDataFlavorSupported) == true

/** The copied or dragged files, without folders and whatever else can't be read. */
internal fun Transferable.readableFiles(): List<File> {
    val fromPortal = portalFlavor?.takeIf(::isDataFlavorSupported)?.let { flavor ->
        runCatching {
            val key = (getTransferData(flavor) as InputStream).use { it.readBytes() }
            retrieveFromPortal(key.decodeToString().trimEnd('\u0000', '\n', '\r'))
        }.getOrNull()
    }
    val files = fromPortal ?: runCatching {
        (getTransferData(DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<File>()
    }.getOrDefault(emptyList())
    return files.filter { it.isFile && it.canRead() }
}

@DBusInterfaceName("org.freedesktop.portal.FileTransfer")
@JvmSuppressWildcards
@Suppress("FunctionName")
internal interface FileTransfer : DBusInterface {
    fun RetrieveFiles(key: String, options: Map<String, Variant<*>>): List<String>
}

private fun retrieveFromPortal(key: String): List<File> =
    DBusConnectionBuilder.forSessionBus().withShared(false).build().use { connection ->
        connection.getRemoteObject(
            "org.freedesktop.portal.Documents",
            "/org/freedesktop/portal/documents",
            FileTransfer::class.java,
        ).RetrieveFiles(key, emptyMap()).map(::File)
    }
