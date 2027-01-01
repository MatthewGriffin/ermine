package chat.stoat.api.internals

import chat.stoat.core.model.schemas.AutumnResource
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URI

class OriginalUrlTest {
    @Test
    fun makesValidLinksOfAnyName() {
        for (name in listOf("plain.png", "【20周年】 レクイエム -Requiem-.mp4", "50% off? #1 [a]+b.png")) {
            val url = URI(AutumnResource(id = "abc", filename = name).originalUrl())
            assertEquals(name, url.path.substringAfterLast('/'))
            assertEquals("/abc/", url.path.removeSuffix(name).takeLast(5))
        }
    }
}
