package chat.stoat.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import kotlin.concurrent.thread

class UpdateDownloadTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val content = ByteArray(600_000) { (it * 31 % 251).toByte() }
    private val file by lazy { File(folder.root, "updates/abc.apk") }
    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val ranges = mutableListOf<String?>()

    /** Answers with a status, extra headers and a body, given where the app wants to go on from. */
    private var answer: (Int) -> Triple<String, String, ByteArray> = { from ->
        if (from == 0) Triple("200 OK", "", content)
        else Triple("206 Partial", "Content-Range: bytes $from-${content.lastIndex}/${content.size}\r\n", content.copyOfRange(from, content.size))
    }
    private var claimedLength: Int? = null

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                server.accept().use { socket ->
                    val lines = generateSequence(socket.getInputStream().bufferedReader()::readLine)
                        .takeWhile { it.isNotEmpty() }.toList()
                    val range = lines.firstOrNull { it.startsWith("Range: ") }?.substringAfter("Range: ")
                    ranges += range
                    val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                    val (status, headers, body) = answer(from)
                    socket.getOutputStream().run {
                        write("HTTP/1.1 $status\r\n${headers}Content-Length: ${claimedLength ?: body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(body)
                        flush()
                    }
                }
            }
        }
    }

    @After
    fun stop() = server.close()

    private fun download(onProgress: (Long) -> Unit = {}) = runBlocking {
        downloadResuming(file, content.size.toLong(), { open() }, onProgress)
    }

    private fun open() = URL("http://127.0.0.1:${server.localPort}/").openConnection() as HttpURLConnection

    private fun leftOver(bytes: Int) {
        file.parentFile!!.mkdirs()
        file.writeBytes(content.copyOf(bytes))
    }

    @Test
    fun downloadsEverythingTheFirstTime() {
        val progress = mutableListOf<Long>()
        download { progress += it }
        assertArrayEquals(content, file.readBytes())
        assertEquals(listOf<String?>(null), ranges)
        assertEquals(progress.sorted(), progress)
        assertEquals(content.size.toLong(), progress.last())
    }

    @Test
    fun goesOnFromWhereItStopped() {
        leftOver(200_000)
        val progress = mutableListOf<Long>()
        download { progress += it }
        assertArrayEquals(content, file.readBytes())
        assertEquals(listOf<String?>("bytes=200000-"), ranges)
        assertEquals(200_000L, progress.first())
    }

    @Test
    fun aFinishedDownloadIsNotRepeated() {
        leftOver(content.size)
        download()
        assertTrue(ranges.isEmpty())
    }

    @Test
    fun startsAgainWhenTheServerSendsEverything() {
        leftOver(200_000)
        answer = { Triple("200 OK", "", content) }
        download()
        assertArrayEquals(content, file.readBytes())
    }

    @Test
    fun aWrongPartIsThrownAway() {
        leftOver(200_000)
        answer = { Triple("206 Partial", "Content-Range: bytes 5-9/10\r\n", ByteArray(5)) }
        assertThrows(IOException::class.java) { download() }
        assertFalse(file.exists())
    }

    @Test
    fun aRefusedPartIsThrownAway() {
        leftOver(200_000)
        answer = { Triple("416 Range Not Satisfiable", "", ByteArray(0)) }
        assertThrows(IOException::class.java) { download() }
        assertFalse(file.exists())
    }

    @Test
    fun aLostConnectionKeepsWhatArrived() {
        answer = { Triple("200 OK", "", content.copyOf(300_000)) }
        claimedLength = content.size
        assertThrows(IOException::class.java) { download() }
        assertArrayEquals(content.copyOf(file.length().toInt()), file.readBytes())
        assertTrue(file.length() > 0)
    }

    @Test
    fun anErrorPageIsNeverSaved() {
        leftOver(200_000)
        answer = { Triple("503 Busy", "", "sorry".toByteArray()) }
        assertThrows(IOException::class.java) { download() }
        assertEquals(200_000L, file.length())
    }

    @Test
    fun neverSavesMoreThanTheUpdate() {
        answer = { Triple("200 OK", "", content + ByteArray(500_000)) }
        assertThrows(IOException::class.java) { download() }
        assertTrue(file.length() <= content.size)
    }

    @Test
    fun cancellingKeepsWhatArrived() = runBlocking {
        var cancelled = false
        val job = launch(Dispatchers.IO) {
            try {
                downloadResuming(file, content.size.toLong(), { open() }) {
                    if (it in 1..<content.size) throw CancellationException("stop")
                }
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        job.join()
        job.cancelAndJoin()
        assertTrue(cancelled)
        val kept = file.length()
        assertTrue(kept in 1..<content.size)
        download()
        assertArrayEquals(content, file.readBytes())
        assertEquals("bytes=$kept-", ranges.last())
    }
}
