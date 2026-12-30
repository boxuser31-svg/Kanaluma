package tv.own.owntv.features.home

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.unit.Density
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.compose.koinViewModel
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.database.OwnTVDatabase
import tv.own.owntv.core.database.entity.CategoryEntity
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpisodeEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.PlaybackProgressEntity
import tv.own.owntv.core.database.entity.ProfileEntity
import tv.own.owntv.core.database.entity.ProfileSourceCrossRef
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.database.entity.WatchHistoryEntity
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
import tv.own.owntv.ui.theme.OwnTVTheme
import java.time.Duration

/** The real Home on a 1920×1080 TV: a film and a show stopped halfway, fifteen channels watched since, and four folders of films. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w1920dp-h1080dp-land-mdpi")
class HomeRowsScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var db: OwnTVDatabase
    private val first = FocusRequester()
    private var opened: String? = null

    @Before fun setUp() {
        val app = RuntimeEnvironment.getApplication()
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
            db.sourceDao().insert(SourceEntity(id = 1, name = "S", type = SourceType.M3U, url = "http://127.0.0.1:1"))
            db.sourceDao().link(ProfileSourceCrossRef(1, 1))
            val hidden = CategoryEntity(id = 2, sourceId = 1, mediaType = MediaType.MOVIE, name = "Hidden", remoteId = "2")
            db.categoryDao().insertAll(
                listOf(
                    CategoryEntity(id = 1, sourceId = 1, mediaType = MediaType.MOVIE, name = "Films", remoteId = "1"), hidden,
                    CategoryEntity(id = 3, sourceId = 1, mediaType = MediaType.MOVIE, name = "XXX", remoteId = "3"),
                    CategoryEntity(id = 4, sourceId = 1, mediaType = MediaType.SERIES, name = "Shows", remoteId = "4"),
                    CategoryEntity(id = 5, sourceId = 1, mediaType = MediaType.LIVE, name = "Live", remoteId = "5"),
                ),
            )
            // The newest films of all are in the hidden and the adult folder.
            db.movieDao().insertAll((1L..90L).map { MovieEntity(id = it, sourceId = 1, categoryId = (it - 1) / 30 + 1, name = "Film%02d".format(it), streamUrl = "u$it", remoteId = "$it", addedAt = it) })
            db.seriesDao().insertSeries((1L..30L).map { SeriesEntity(id = it, sourceId = 1, categoryId = 4, name = "Show%02d".format(it), remoteId = "$it", addedAt = it) })
            db.seriesDao().upsertEpisodes((1L..2L).map { EpisodeEntity(id = it, seriesId = 7, seasonNumber = 1, episodeNumber = it.toInt(), name = "Part $it", streamUrl = "e$it", remoteId = "$it") })
            db.channelDao().insertAll((1L..15L).map { ChannelEntity(id = it, sourceId = 1, categoryId = 5, name = "Channel%02d".format(it), streamUrl = "c$it", remoteId = "$it") })
            (1L..15L).forEach { db.historyDao().record(WatchHistoryEntity(profileId = 1, mediaType = MediaType.LIVE, itemId = it, watchedAt = 1_000_000 + it)) }
            db.progressDao().save(PlaybackProgressEntity(profileId = 1, mediaType = MediaType.MOVIE, itemId = 5, positionMs = 600_000, durationMs = 6_000_000, updatedAt = 1_000))
            db.progressDao().save(PlaybackProgressEntity(profileId = 1, mediaType = MediaType.EPISODE, itemId = 1, positionMs = 600_000, durationMs = 2_400_000, updatedAt = 900))
            GlobalContext.get().get<CustomizationStore>().setCategoryHidden(1, MediaType.MOVIE, CustomizeKeys.category(hidden), true)
            GlobalContext.get().get<SettingsRepository>().setActiveProfile(1)
        }
    }

    @After fun tearDown() { stopKoin(); db.close() }

    /** Lets [ms] of the app's time pass, with real time for the database's own threads. */
    private fun pass(ms: Long) = repeat((ms / 16).toInt().coerceAtLeast(1)) {
        Thread.sleep(3)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        rule.mainClock.advanceTimeBy(16)
    }

    private fun press(k: Key) { rule.onRoot().performKeyInput { keyDown(k); keyUp(k) }; pass(400) }
    private fun focused(): String = rule.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString("/") ?: "?" }

    /** The titles on screen that start with [prefix], left to right. */
    private fun titles(prefix: String): List<String> = rule.onAllNodes(hasText(prefix, substring = true)).fetchSemanticsNodes()
        .filter { it.layoutInfo.isPlaced }.sortedBy { it.positionInRoot.x }
        .mapNotNull { n -> n.config.getOrNull(SemanticsProperties.Text)?.firstOrNull { it.text.startsWith(prefix) }?.text }

    private fun top(text: String): Float = rule.onAllNodes(hasText(text)).fetchSemanticsNodes().single().positionInRoot.y

    private fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                OwnTVTheme(ThemeMode.DARK, AccentColor.AMBER, true) {
                    HomeScreen(
                        vm = koinViewModel<HomeViewModel>().also { it.refresh(1) }, movieVm = koinViewModel(), seriesVm = koinViewModel(),
                        onPlayMovie = { id, at -> opened = "play film $id at $at" },
                        onPlayEpisode = { show, id, at -> opened = "play episode $id of $show at $at" },
                        onPlayChannel = { id, _ -> opened = "channel $id" },
                        onActivateTrending = { _, _ -> },
                        onOpenMovie = { opened = "open ${it.name}" }, onOpenSeries = { opened = "open ${it.name}" },
                        onOpenTrendingSearch = {}, onChildFocused = {}, firstRowFocusRequester = first,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        var waited = 0
        while (titles("Film").isEmpty() && waited++ < 60) pass(100)
        pass(500)
        rule.runOnUiThread { first.requestFocus() }
        pass(500)
    }

    @Test fun `films and shows stand in Keep watching after many channels`() {
        show()
        assertTrue(focused(), focused().contains("Channel15"))
        repeat(3) { press(Key.DirectionRight) }
        assertTrue(focused(), focused().contains("Film05"))
        press(Key.DirectionCenter)
        assertEquals("play film 5 at 600000", opened)
        press(Key.DirectionRight)
        assertTrue(focused(), focused().contains("Show07"))
        press(Key.DirectionCenter)
        assertEquals("play episode 1 of 7 at 600000", opened)
        press(Key.DirectionRight)
        assertTrue(focused(), focused().contains("Channel12"))
    }

    @Test fun `the new rows follow, newest first, without hidden and adult folders`() {
        show()
        assertTrue(top("Keep watching") < top("New movies"))
        press(Key.DirectionDown)
        assertTrue(focused(), focused().contains("Film30"))
        press(Key.DirectionCenter)
        assertEquals("open Film30", opened)
        press(Key.DirectionRight)
        assertTrue(focused(), focused().contains("Film29"))
        // No film of the hidden (31–60) or the adult folder (61–90), anywhere on Home.
        assertTrue(titles("Film").toString(), titles("Film").all { it <= "Film30" })
        press(Key.DirectionDown)
        assertTrue(focused(), focused().contains("Show"))
        assertTrue(top("New movies") < top("New series"))
    }
}
