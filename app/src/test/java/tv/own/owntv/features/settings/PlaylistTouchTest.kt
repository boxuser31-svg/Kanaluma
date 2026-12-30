package tv.own.owntv.features.settings

import android.app.Application
import android.content.pm.PackageManager
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.unit.Density
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.context.GlobalContext
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.own.owntv.core.database.OwnTVDatabase
import tv.own.owntv.core.database.entity.ProfileEntity
import tv.own.owntv.core.database.entity.ProfileSourceCrossRef
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.di.coreModule
import tv.own.owntv.core.di.dataModule
import tv.own.owntv.core.di.databaseModule
import tv.own.owntv.core.model.SourceType
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.theme.AccentColor
import tv.own.owntv.core.theme.ThemeMode
import tv.own.owntv.di.appModule
import tv.own.owntv.di.playerModule
import tv.own.owntv.ui.components.TouchScreen
import tv.own.owntv.ui.theme.OwnTVTheme
import java.time.Duration

/** Settings › Playlists on a tablet, with a finger only: nothing there ever takes focus. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w1920dp-h1200dp-land-mdpi")
class PlaylistTouchTest {
    // Before the page opens: Android then says "touch", and buttons and rows refuse focus.
    @get:Rule(order = 0) val finger = object : ExternalResource() {
        override fun before() = InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        override fun after() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var db: OwnTVDatabase

    @Before fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_TOUCHSCREEN, true)
        TouchScreen.detect(app)
        db = Room.inMemoryDatabaseBuilder(app, OwnTVDatabase::class.java)
            .setDriver(androidx.sqlite.driver.bundled.BundledSQLiteDriver()).build()
        if (!androidx.work.WorkManager.isInitialized()) androidx.work.WorkManager.initialize(app, androidx.work.Configuration.Builder().build())
        startKoin {
            allowOverride(true)
            androidContext(app)
            modules(coreModule, appModule, databaseModule, dataModule, playerModule, module { single { db } })
        }
        runBlocking {
            db.profileDao().insert(ProfileEntity(id = 1, name = "P", avatarColor = 0))
            (1L..2L).forEach {
                db.sourceDao().insert(SourceEntity(id = it, name = "Playlist $it", type = SourceType.XTREAM, url = "http://127.0.0.1:$it", username = "u$it", password = "p"))
                db.sourceDao().link(ProfileSourceCrossRef(1, it))
            }
            GlobalContext.get().get<SettingsRepository>().setActiveProfile(1)
        }
    }

    @After fun tearDown() {
        stopKoin(); db.close()
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_TOUCHSCREEN, false)
        TouchScreen.detect(app)
    }

    private fun pass(ms: Long) = repeat((ms / 16).toInt()) {
        Thread.sleep(3)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        rule.mainClock.advanceTimeBy(16)
    }

    private fun count(text: String) = rule.onAllNodes(hasText(text) and hasClickAction()).fetchSemanticsNodes().size
    private fun tap(text: String) { rule.onNode(hasText(text) and hasClickAction()).performTouchInput { click() }; pass(400) }

    private fun show() {
        rule.mainClock.autoAdvance = false
        lateinit var input: InputModeManager
        rule.setContent {
            input = LocalInputModeManager.current
            CompositionLocalProvider(LocalDensity provides Density(1.8f, 1f)) {
                OwnTVTheme(ThemeMode.DARK, AccentColor.AMBER, true) { ManageSourcesScreen(onBack = {}, modifier = Modifier.fillMaxSize()) }
            }
        }
        var waited = 0
        while (count("Playlist 1") == 0 && waited++ < 60) pass(100)
        pass(500)
        assertEquals(InputMode.Touch, input.inputMode)
    }

    @Test fun `the first playlist's buttons are there without a tap`() {
        show()
        rule.onNode(hasText("Edit") and hasClickAction()).assertIsDisplayed()
        rule.onNode(hasText("Delete") and hasClickAction()).assertIsDisplayed()
    }

    @Test fun `a tapped playlist is the one Edit opens, and Save is there`() {
        show()
        tap("Playlist 2")
        tap("Edit")
        assertEquals(1, count("Playlist 2"))
        assertEquals(0, count("Playlist 1"))
        assertEquals(1, count(rule.activity.getString(tv.own.owntv.R.string.setup_update_source_save)))
    }

    @Test fun `after editing one playlist another can be chosen`() {
        show()
        tap("Edit")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        pass(400)
        tap("Playlist 2")
        tap("Edit")
        assertEquals(1, count("Playlist 2"))
        assertEquals(0, count("Playlist 1"))
    }
}
