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
    fun wideAndTallPicturesAreNoStrips() {
        assertEquals(DpSize(420.dp, 105.dp), chatMediaSize(6000, 300))
        assertEquals(DpSize(184.dp, 460.dp), chatMediaSize(300, 6000))
        // Not bigger than they are
        assertEquals(DpSize(420.dp, 20.dp), chatMediaSize(600, 20))
        // Two screens side by side still show whole
        assertEquals(118.125.dp, chatMediaSize(3840, 1080).height)
    }

    @Test
    fun onlyBigStillPicturesUseThePreview() {
        fun url(type: String, side: Long, animated: Boolean?, height: Long = side / 2) = AutumnResource(
            id = "id", filename = "a", contentType = type,
            metadata = Metadata("Image", side, height, animated), size = 1000,
        ).chatImageUrl
        assertFalse(url("image/jpeg", 8160, null).endsWith("/a"))
        assertFalse(url("image/png", 8160, false).endsWith("/a"))
        assertTrue(url("image/gif", 8160, true).endsWith("/a"))
        assertTrue(url("image/webp", 8160, null).endsWith("/a"))
        assertTrue(url("image/jpeg", 1280, false).endsWith("/a"))
        // Cut ones need the sharpness
        assertTrue(url("image/jpeg", 8160, null, height = 300).endsWith("/a"))
    }
}
