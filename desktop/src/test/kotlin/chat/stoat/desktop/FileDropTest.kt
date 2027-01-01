package chat.stoat.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import chat.stoat.composables.chat.ReceiveDroppedFiles
import chat.stoat.composables.chat.receiveDroppedFiles
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.Color
import java.awt.Frame
import java.awt.Point
import java.awt.Robot
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.dnd.DnDConstants
import java.awt.dnd.DragSource
import java.awt.event.InputEvent
import java.io.File
import java.util.concurrent.TimeUnit

/** Drags files from one program to another with the mouse. That needs a real screen, so it only runs on Windows, as on GitHub. */
class FileDropTest {
    @Test
    fun takesFilesAnywhereInTheWindow() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val files = listOf("one.txt", "two \u00fc.png").map { name ->
            File(File(System.getProperty("java.io.tmpdir"), "drop").apply { mkdirs() }, name).apply { writeText(name) }
        }
        val window = start("chat.stoat.desktop.DropWindow")
        val source = start("chat.stoat.desktop.DropSource", *files.map { it.path }.toTypedArray())
        try {
            val said = mutableListOf<String>()
            val reader = window.inputReader(Charsets.UTF_8)
            while (reader.readLine().also { println("window: $it") } != "ready") Unit
            source.inputReader(Charsets.UTF_8).readLine()
            Thread.sleep(1500)
            for (place in listOf(Point(500, 400), Point(320, 215))) {
                drag(Point(40, 40), place)
                Thread.sleep(1500)
                while (reader.ready()) said += reader.readLine()
            }
            val expected = "took one.txt, two \u00fc.png"
            assertEquals("The window said $said", listOf(expected, expected), said.filter { it.startsWith("took") })
        } finally {
            window.destroyForcibly().waitFor(5, TimeUnit.SECONDS)
            source.destroyForcibly().waitFor(5, TimeUnit.SECONDS)
        }
    }

    private fun drag(from: Point, to: Point) = Robot().run {
        mouseMove(from.x, from.y)
        delay(300)
        mousePress(InputEvent.BUTTON1_DOWN_MASK)
        for (step in 1..30) {
            mouseMove(from.x + (to.x - from.x) * step / 30, from.y + (to.y - from.y) * step / 30)
            delay(30)
        }
        delay(500)
        mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
    }

    /** With the Java that's packed with the app where it's known, as only that one has the app's window frame. */
    private fun start(main: String, vararg arguments: String): Process {
        val java = File(System.getenv("JAVA_HOME_25_X64") ?: System.getProperty("java.home"), "bin/java").path
        val classPath = File.createTempFile("classes", ".txt")
        classPath.writeText("-cp \"${System.getProperty("java.class.path").replace("\\", "\\\\")}\"")
        return ProcessBuilder(
            java, "-Dstdout.encoding=UTF-8", "-Dsun.java2d.uiScale=1", "@${classPath.path}", main, *arguments,
        ).redirectError(ProcessBuilder.Redirect.INHERIT).start()
    }
}

object DropWindow {
    @JvmStatic
    fun main(args: Array<String>) = application {
        val state = rememberWindowState(position = WindowPosition(200.dp, 200.dp), size = DpSize(600.dp, 400.dp))
        Window(onCloseRequest = {}, state = state, undecorated = !hasNativeFrame) {
            ReceiveDroppedFiles(enabled = true) { files ->
                println("took ${files.joinToString { it.file.name }}")
            }
            Column(Modifier.fillMaxSize().receiveDroppedFiles()) {
                TitleBar(state, onClose = {})
                Box(Modifier.fillMaxSize())
            }
            androidx.compose.runtime.LaunchedEffect(Unit) {
                println("own frame: $hasNativeFrame")
                println("ready")
            }
        }
    }
}

/** Stands in for a file manager. */
object DropSource {
    @JvmStatic
    fun main(args: Array<String>) {
        val files = args.map(::File)
        val content = object : Transferable {
            override fun getTransferDataFlavors() = arrayOf(DataFlavor.javaFileListFlavor)
            override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.javaFileListFlavor
            override fun getTransferData(flavor: DataFlavor) = files
        }
        val frame = Frame().apply {
            isUndecorated = true
            isAlwaysOnTop = true
            background = Color.ORANGE
            setBounds(10, 10, 80, 80)
        }
        DragSource.getDefaultDragSource().createDefaultDragGestureRecognizer(frame, DnDConstants.ACTION_COPY) {
            it.startDrag(null, content)
        }
        frame.isVisible = true
        println("shown")
        Thread.sleep(60_000)
    }
}
