package chat.stoat.desktop

import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import kotlin.concurrent.thread

/**
 * Two copies of the app would overwrite each other's settings. Starting it again brings up the window
 * of the one that's running, which may be hidden.
 */
class SingleInstance(private val directory: File) {
    // Held until the app ends
    private var lock: FileLock? = null

    /** With [takesOver], the copy that's running ends first, see [openInstalledVersion]. */
    fun claim(takesOver: Boolean = false): Boolean {
        val channel = RandomAccessFile(File(directory, "lock"), "rw").channel
        lock = channel.tryLock()
        if (lock == null && takesOver) {
            File(directory, TAKEOVER).createNewFile()
            val end = System.nanoTime() + 15_000_000_000
            while (lock == null && System.nanoTime() < end) {
                Thread.sleep(20)
                lock = channel.tryLock()
            }
        }
        File(directory, TAKEOVER).takeIf { takesOver }?.delete()
        if (lock == null) File(directory, REQUEST).writeText(System.nanoTime().toString())
        return lock != null
    }

    fun forgetTakeover() {
        File(directory, TAKEOVER).delete()
    }

    fun isTakenOver() = File(directory, TAKEOVER).exists()

    fun onStartedAgain(action: () -> Unit) {
        val watcher = directory.toPath().fileSystem.newWatchService()
        directory.toPath().register(watcher, ENTRY_CREATE, ENTRY_MODIFY)
        thread(name = "started again", isDaemon = true) {
            while (true) {
                val key = watcher.take()
                if (key.pollEvents().any { it.context()?.toString() == REQUEST }) action()
                if (!key.reset()) return@thread
            }
        }
    }

    private companion object {
        const val REQUEST = "show"
        const val TAKEOVER = "takeover"
    }
}
