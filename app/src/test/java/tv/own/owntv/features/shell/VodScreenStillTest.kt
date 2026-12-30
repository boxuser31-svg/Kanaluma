package tv.own.owntv.features.shell

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.unit.Density
import androidx.room.Room
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.own.owntv.core.database.OwnTVDatabase
import tv.own.owntv.core.database.entity.CategoryEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.ProfileEntity
import tv.own.owntv.core.database.entity.ProfileSourceCrossRef
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.di.coreModule
import tv.own.owntv.core.di.dataModule
import tv.own.owntv.core.di.databaseModule
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.model.SourceType
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.theme.AccentColor
import tv.own.owntv.core.theme.ThemeMode
import tv.own.owntv.di.appModule
import tv.own.owntv.di.playerModule
import tv.own.owntv.features.movies.MoviesScreen
import tv.own.owntv.features.series.SeriesScreen
import tv.own.owntv.features.shell.components.TopMenuReserve
import tv.own.owntv.ui.theme.OwnTVTheme
import java.net.InetSocketAddress
import java.time.Duration

/** The real Movies and Series screens on a 1920×1080 TV, driven with the remote's keys: the posters stay where they are. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w1920dp-h1080dp-land-mdpi")
abstract class VodScreenStill(private val series: Boolean) {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var db: OwnTVDatabase
    private lateinit var panel: HttpServer
    private lateinit var settings: SettingsRepository

    @Before fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(app, OwnTVDatabase::class.java)
            .setDriver(androidx.sqlite.driver.bundled.BundledSQLiteDriver()).build()
        panel = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { x ->
                val body = """{"info":{"plot":"A plot.","rating":"9.9"}}""".toByteArray()
                x.sendResponseHeaders(200, body.size.toLong()); x.responseBody.use { it.write(body) }
            }
            start()
        }
        if (!androidx.work.WorkManager.isInitialized()) androidx.work.WorkManager.initialize(app, androidx.work.Configuration.Builder().build())
        startKoin {
            allowOverride(true)
            androidContext(app)
            modules(coreModule, appModule, databaseModule, dataModule, playerModule, module { single { db } })
        }
        settings = GlobalContext.get().get()
        runBlocking {
            db.profileDao().insert(ProfileEntity(id = 1, name = "P", avatarColor = 0))
            db.sourceDao().insert(SourceEntity(id = 1, name = "S", type = SourceType.XTREAM, url = "http://127.0.0.1:${panel.address.port}", username = "u", password = "p"))
            db.sourceDao().link(ProfileSourceCrossRef(1, 1))
            val type = if (series) MediaType.SERIES else MediaType.MOVIE
            db.categoryDao().insertAll((1L..3L).map { CategoryEntity(id = it, sourceId = 1, mediaType = type, name = "Cat$it", remoteId = "$it") })
            val ids = 1L..3000L
            if (series) db.seriesDao().insertSeries(ids.map { SeriesEntity(id = it, sourceId = 1, categoryId = (it - 1) / 1000 + 1, name = "Film%04d".format(it), remoteId = "$it", sortOrder = it.toInt()) })
            else db.movieDao().insertAll(ids.map { MovieEntity(id = it, sourceId = 1, categoryId = (it - 1) / 1000 + 1, name = "Film%04d".format(it), streamUrl = "u$it", remoteId = "$it", sortOrder = it.toInt()) })
            settings.setActiveProfile(1)
            settings.setVodLayout(SettingsRepository.VodLayout.CINEMATIC)
        }
    }

    @After fun tearDown() { stopKoin(); panel.stop(0); db.close() }

    /** Lets [ms] of the app's time pass, with real time for the database's own threads. */
    private fun pass(ms: Long, each: () -> Unit = {}) {
        repeat((ms / 16).toInt().coerceAtLeast(1)) {
            Thread.sleep(3)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            rule.mainClock.advanceTimeBy(16)
            each()
        }
    }

    private fun posters(): Map<String, Pair<Int, Int>> = rule.onAllNodes(hasText("Film", substring = true)).fetchSemanticsNodes()
        .filter { it.layoutInfo.isPlaced } // a poster scrolled away waits, unplaced, to be used again
        .mapNotNull { n -> n.config.getOrNull(SemanticsProperties.Text)?.firstOrNull { it.text.startsWith("Film") }?.let { it.text to (n.positionInRoot.x.toInt() to n.positionInRoot.y.toInt()) } }.toMap()

    private fun focused(): String = rule.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString("/") ?: "?" }
    private fun press(k: Key) = rule.onRoot().performKeyInput { keyDown(k); keyUp(k) }
    private fun column(name: String) = posters().getValue(name).first
    /** The y of every row in the grid's own area, under the toolbar (the focused poster is lifted a little). */
    private fun rows() = posters().values.map { it.second }.filter { it in 470..1079 }.sorted().fold(emptyList<Int>()) { a, y -> if (a.isEmpty() || y - a.last() > 40) a + y else a }
    private fun number(film: String) = film.removePrefix("Film").toInt()
    /** Posters across: how much further the second row's first film is than the first row's. */
    private fun columns(): Int = posters().entries.filter { it.value.first in 60..90 && it.value.second in 470..1079 }.map { number(it.key) }.sorted().let { it[1] - it[0] }
    private fun focusedFilm() = focused().split('/').firstOrNull { it.startsWith("Film") } ?: error("focus is on: ${focused()}")
    private fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1.8f, 1f)) {
                OwnTVTheme(ThemeMode.DARK, AccentColor.AMBER, true) {
                    val page = Modifier.fillMaxSize().padding(top = TopMenuReserve)
                    if (series) SeriesScreen(onFullscreen = {}, onChildFocused = {}, modifier = page) else MoviesScreen(onFullscreen = {}, onChildFocused = {}, modifier = page)
                }
            }
        }
        var waited = 0
        while (posters().isEmpty() && waited++ < 60) pass(100)
        pass(1000)
        var tries = 0
        while (!focused().contains("Film") && tries++ < 5) { press(Key.DirectionDown); pass(300) }
    }

    @Test fun `up and down keep the column`() {
        show()
        repeat(4) { press(Key.DirectionRight); pass(100) }
        val step = columns()
        var at = number(focusedFilm())
        assertTrue("$at", at % 1000 == 5)
        repeat(6) { press(Key.DirectionDown); pass(400); at += step; assertEquals("Film%04d".format(at), focusedFilm()) }
        repeat(4) { press(Key.DirectionUp); pass(400); at -= step; assertEquals("Film%04d".format(at), focusedFilm()) }
        // Held down: presses faster than the list scrolls, through titles not loaded yet.
        repeat(40) { press(Key.DirectionDown); pass(48) }; pass(1500)
        val deep = number(focusedFilm())
        assertTrue("from $at to $deep", deep > at + 20 * step && (deep - at) % step == 0)
        repeat(20) { press(Key.DirectionUp); pass(48) }; pass(1500)
        val back = number(focusedFilm())
        assertTrue("from $deep to $back", back < deep - 10 * step && (deep - back) % step == 0)
    }

    @Test fun `two whole rows show, and stay put while a film's details arrive`() {
        show()
        assertEquals(2, rows().size)
        press(Key.DirectionDown); pass(400)
        val before = posters()
        assertEquals(columns() + 1, number(focusedFilm()) % 1000)
        pass(3000) // the panel's details for the film are written meanwhile, which reloads the list
        assertEquals(before, posters())
        press(Key.DirectionRight); pass(400)
        assertEquals(before.keys, posters().keys)
    }

    @Test fun `titles not loaded yet hold their place`() {
        show()
        repeat(30) {
            press(Key.DirectionDown); pass(32)
            val ys = rows()
            // The highlight keeps up with a held key.
            assertTrue("${focused()} at ${posters()[focusedFilm()]}", posters()[focusedFilm()]?.second in 0..1079)
            assertTrue("rows at $ys, focus ${focused()}: ${posters().entries.sortedBy { it.value.second }}", ys.zipWithNext().all { (a, b) -> b - a > 200 })
        }
    }

    @Test fun `the separate panels' grid keeps the column too`() {
        runBlocking { settings.setVodLayout(SettingsRepository.VodLayout.SEPARATE) }
        show()
        // Down lands in the category column first; right from there is the grid.
        repeat(4) { press(Key.DirectionRight); pass(300) }
        val x = column(focusedFilm())
        val from = number(focusedFilm())
        repeat(8) { press(Key.DirectionDown); pass(400); assertTrue(kotlin.math.abs(column(focusedFilm()) - x) <= 1) }
        val down = number(focusedFilm())
        assertTrue("$from to $down", down > from)
        repeat(8) { press(Key.DirectionUp); pass(400) }
        assertEquals(from, number(focusedFilm()))
    }

    @Test fun `a category opens on its first title`() {
        show()
        repeat(30) { press(Key.DirectionDown); pass(100) }; pass(1500)
        press(Key.DirectionLeft); pass(300)
        repeat(12) { if (!focused().contains("Cat2")) { press(Key.DirectionDown); pass(100) } }
        press(Key.DirectionCenter); pass(2000)
        assertEquals("Film1001", focusedFilm())
        assertTrue(column("Film%04d".format(1001 + columns())) in 60..90)
        assertEquals(2, rows().size)
    }
}

class MoviesScreenStillTest : VodScreenStill(series = false)

class SeriesScreenStillTest : VodScreenStill(series = true)
