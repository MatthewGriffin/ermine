package chat.stoat.composables.chat

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import chat.stoat.core.model.schemas.AutumnResource
import chat.stoat.core.model.schemas.Metadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMediaSizeTest {
    @Test
    fun bigPhotosFitAndKeepTheirShape() {
        assertEquals(DpSize(345.dp, 460.dp), chatMediaSize(3072, 4096))
        assertEquals(DpSize(420.dp, 315.dp), chatMediaSize(8160, 6120))
    }

    @Test
    fun smallPicturesAreNotStretched() {
        assertEquals(DpSize(100.dp, 50.dp), chatMediaSize(100, 50))
    }

    @Test
    fun oddOrMissingSizesStillWork() {
        assertEquals(1.dp, chatMediaSize(1, 100_000).width)
        assertEquals(DpSize(420.dp, 420.dp), chatMediaSize(null, 0))
    }

    @Test
    fun onlyBigStillPicturesUseThePreview() {
        fun url(type: String, side: Long, animated: Boolean?) = AutumnResource(
            id = "id", filename = "a", contentType = type,
            metadata = Metadata("Image", side, 10, animated),
        ).chatImageUrl
        assertFalse(url("image/jpeg", 8160, null).endsWith("/a"))
        assertFalse(url("image/png", 8160, false).endsWith("/a"))
        assertTrue(url("image/gif", 8160, true).endsWith("/a"))
        assertTrue(url("image/webp", 8160, null).endsWith("/a"))
        assertTrue(url("image/jpeg", 1280, false).endsWith("/a"))
    }
}
