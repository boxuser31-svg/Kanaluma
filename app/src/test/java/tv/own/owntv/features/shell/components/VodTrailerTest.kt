package tv.own.owntv.features.shell.components

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** When a title's silent trailer plays, and that moving on ends it at once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class VodTrailerTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private var id by mutableStateOf<Long?>(1)
    private var stored by mutableStateOf<String?>("one")
    private var allowed by mutableStateOf(true)
    private var playing: String? = null

    private fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent { playing = rememberRestedTrailer(id, stored, allowed) }
        rule.mainClock.advanceTimeByFrame()
    }

    /** A change made by the test is seen by the screen from the next frame. */
    private fun change(block: () -> Unit) { rule.runOnIdle(block); rule.waitForIdle(); rule.mainClock.advanceTimeByFrame() }

    private fun after(ms: Long): String? { rule.mainClock.advanceTimeBy(ms); rule.waitForIdle(); return playing }

    @Test
    fun `a trailer starts only after a rest and ends when the highlight moves`() {
        show()
        assertNull(after(TRAILER_REST_MS - 500))
        assertEquals("one", after(1_000))
        change { id = 2; stored = "two" }
        assertNull(after(100))
        assertEquals("two", after(TRAILER_REST_MS + 100))
    }

    @Test
    fun `passing over titles never starts one`() {
        show()
        repeat(6) { change { id = 10L + it }; assertNull(after(TRAILER_REST_MS / 2)) }
    }

    @Test
    fun `nothing plays while not allowed, and the rest starts over after`() {
        show()
        assertEquals("one", after(TRAILER_REST_MS + 100))
        change { allowed = false }
        assertNull(after(100))
        change { allowed = true }
        assertNull(after(TRAILER_REST_MS / 2))
        assertEquals("one", after(TRAILER_REST_MS))
    }

    @Test
    fun `a title without a trailer plays nothing`() {
        stored = null
        show()
        assertNull(after(TRAILER_REST_MS * 2))
    }
}
