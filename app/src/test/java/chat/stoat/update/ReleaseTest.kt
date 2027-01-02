package chat.stoat.update

import chat.stoat.api.StoatJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseTest {
    private fun release(tag: String) = Release(tag, "https://example.com")

    @Test
    fun versionsAreOrderedByNumberNotText() {
        assertEquals(10_001, release("v1.0.1").versionCode)
        val codes = listOf("v1.0.9", "v1.0.10", "v1.2.0", "v1.10.0", "v2.0.0").map { release(it).versionCode!! }
        assertEquals(codes.sorted(), codes)
    }

    @Test
    fun otherTagsAreIgnored() {
        for (tag in listOf("nightly", "v1.0", "v1.0.0-beta", "v1.100.0", "v1.-1.0", "")) {
            assertNull(tag, release(tag).versionCode)
        }
    }

    @Test
    fun picksTheApkForThePhone() {
        val json = """{"tag_name":"v1.0.1","html_url":"https://example.com/r","draft":false,"assets":[
            {"name":"SHA256SUMS.txt","size":1,"browser_download_url":"https://example.com/s"},
            {"name":"Stoatmeal-1.0.1-x86_64.apk","size":2,"browser_download_url":"https://example.com/x","digest":null},
            {"name":"Stoatmeal-1.0.1-arm64-v8a.apk","size":3,"browser_download_url":"https://example.com/a","digest":"sha256:ABCD"}]}"""
        val release = StoatJson.decodeFromString(Release.serializer(), json)
        val apk = release.apkFor(listOf("arm64-v8a", "armeabi-v7a", "armeabi"))!!
        assertEquals("https://example.com/a", apk.url)
        assertEquals("abcd", apk.sha256)
        assertNull(release.apkFor(listOf("armeabi-v7a")))
        assertNull(release.apkFor(listOf("x86_64"))!!.sha256)
    }

    @Test
    fun notesEndWhereTheDownloadsStart() {
        fun notes(body: String?) = Release(tag = "v1.0.7", page = "", body = body).notes
        assertEquals("- One\n- Two", notes("- One\r\n- Two\r\n\r\n<!-- downloads -->\r\n| For | File |"))
        assertEquals("", notes("Most phones need the **arm64-v8a** file."))
        assertEquals("", notes(null))
    }
}
