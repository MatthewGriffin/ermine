package chat.stoat.composables.generic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScrollHandleTest {
    private fun handle(offset: Int, content: Int = 1000) =
        ScrollHandle.of(offset, content, viewport = 200, track = 200f, shortest = 20f)

    @Test
    fun showsWhereYouAre() {
        assertEquals(0f, handle(0)!!.top, 0.01f)
        assertEquals(40f, handle(0)!!.length, 0.01f)
        assertEquals(160f, handle(800)!!.top, 0.01f)
    }

    @Test
    fun goesWhereItIsDragged() {
        val start = handle(400)!!
        assertEquals(400f, start.distanceTo(160f), 0.01f)
        assertEquals(400f, start.distanceTo(9999f), 0.01f)
        assertEquals(-400f, start.distanceTo(-50f), 0.01f)
    }

    @Test
    fun staysUsableInLongListsAndHidesInShortOnes() {
        assertEquals(20f, handle(0, content = 1_000_000)!!.length, 0.01f)
        assertNull(handle(0, content = 200))
        assertNull(handle(Int.MAX_VALUE))
    }
}
