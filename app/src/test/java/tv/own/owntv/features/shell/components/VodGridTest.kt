package tv.own.owntv.features.shell.components

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VodGridTest {
    private fun height(room: Int): Dp = vodPosterHeight(room.dp, caption = 30.dp, gap = 20.dp, min = 100.dp, max = 160.dp)

    @Test
    fun `whole rows fill the room`() {
        // Two rows: 2 × (height + 30) + 20.
        assertEquals(120.dp, height(320))
        assertEquals(160.dp, height(400))
        // A little more room starts a third row rather than growing the posters.
        assertEquals(110.dp, height(460))
    }

    @Test
    fun `a row that would get too small is left out`() {
        assertEquals(160.dp, height(230))
        assertEquals(100.dp, height(40))
    }

    @Test
    fun `up and down keep the column`() {
        assertEquals(15, verticalStep(5, down = true, columns = 10, count = 100))
        assertEquals(5, verticalStep(15, down = false, columns = 10, count = 100))
        assertNull(verticalStep(5, down = false, columns = 10, count = 100))
        // A shorter last row: its last title, then nowhere.
        assertEquals(22, verticalStep(15, down = true, columns = 10, count = 23))
        assertNull(verticalStep(21, down = true, columns = 10, count = 23))
    }

    @Test
    fun `the grid moves only when the row is not on screen`() {
        assertEquals(3, firstRowShowing(row = 4, first = 3, rows = 2))
        assertEquals(4, firstRowShowing(row = 5, first = 3, rows = 2))
        assertEquals(2, firstRowShowing(row = 2, first = 3, rows = 2))
    }
}
