package tv.own.owntv.features.shell.components

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tv.own.owntv.core.nav.MainSection
import tv.own.owntv.core.settings.SettingsRepository.NavLength
import tv.own.owntv.core.settings.SettingsRepository.NavSize
import tv.own.owntv.core.theme.AccentColor
import tv.own.owntv.core.theme.ThemeMode
import tv.own.owntv.ui.theme.OwnTVTheme

/** The top menu as a 1920×1080 TV shows it, with every section on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w960dp-h540dp-land-xhdpi")
class StageTopMenuTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val openTab = FocusRequester()
    private var chosen: MainSection? = null

    private fun show(selected: MainSection) = rule.setContent {
        OwnTVTheme(ThemeMode.DARK, AccentColor.AMBER, true) {
            StageRail(
                top = true, state = RailState.PINNED, size = NavSize.NORMAL, length = NavLength.entries.first(),
                selected = selected, visibleSections = MainSection.entries.toSet(), onSelect = { chosen = it },
                count = { null }, detail = { null }, profileName = "R", profileLine = "", onSwitchProfile = {}, onPickAvatar = {},
                selectedItemFocusRequester = openTab, contentFocusRequester = FocusRequester(), onFocused = {}, nowPlaying = null, onNowPlaying = {},
            )
        }
    }

    @Test fun `Home is the first tab, and is the open one on Home`() {
        show(MainSection.HOME)
        rule.runOnUiThread { openTab.requestFocus() }
        rule.waitForIdle()
        rule.onNodeWithText("Home").assertIsFocused().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(MainSection.HOME, chosen)
        val home = rule.onNodeWithText("Home").fetchSemanticsNode().positionInRoot.x
        assertTrue(home < rule.onNodeWithText("TV Guide").fetchSemanticsNode().positionInRoot.x)
        assertFalse(MainSection.HOME in TopBarInMore)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) fun `the whole menu fits on the screen without scrolling`() {
        show(MainSection.MOVIES)
        val bar = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)).fetchSemanticsNode()
        val range = bar.config[SemanticsProperties.HorizontalScrollAxisRange]
        println("TOPMENU width=${bar.size.width} overflow=${range.maxValue()}")
        assertEquals(0f, range.maxValue())
    }
}
