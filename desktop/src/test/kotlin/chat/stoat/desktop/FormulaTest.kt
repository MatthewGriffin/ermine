package chat.stoat.desktop

import io.ratex.RaTeXEngine
import io.ratex.measure
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The part that reads formulas is different on each system, so this checks that it's there. */
class FormulaTest {
    @Test
    fun readsAFormula() = runBlocking {
        val size = RaTeXEngine.parse("\\frac{a}{b}", true).measure(20f)
        assertTrue("$size", size.widthPx > 5 && size.totalHeightPx > 20)
    }

    @Test
    fun refusesABrokenOne() {
        assertThrows(Exception::class.java) { runBlocking { RaTeXEngine.parse("\\frac{", true) } }
    }
}
