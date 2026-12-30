package tv.own.owntv.features.shell

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
import tv.own.owntv.core.database.OwnTVDatabase
import tv.own.owntv.core.database.entity.CategoryEntity
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.database.entity.ProfileEntity
import tv.own.owntv.core.database.entity.ProfileSourceCrossRef
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.database.entity.WatchHistoryEntity
import tv.own.owntv.core.di.coreModule
import tv.own.owntv.core.di.dataModule
import tv.own.owntv.core.di.databaseModule
import tv.own.owntv.core.epg.EpgSourceStore
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.model.SourceType
import tv.own.owntv.core.nav.MainSection
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.theme.AccentColor
import tv.own.owntv.core.theme.ThemeMode
import tv.own.owntv.di.appModule
import tv.own.owntv.di.playerModule
import tv.own.owntv.features.epg.EpgScreen
import tv.own.owntv.features.home.HomeScreen
import tv.own.owntv.features.home.HomeViewModel
import tv.own.owntv.features.home.homeTileSections
import tv.own.owntv.features.shell.components.LooksPopup
import tv.own.owntv.features.shell.components.TopMenuReserve
import tv.own.owntv.ui.stage.stageBackground
import tv.own.owntv.ui.theme.LocalBackground
import tv.own.owntv.ui.theme.LookOptions
import tv.own.owntv.ui.theme.LookSwitcher
import tv.own.owntv.ui.theme.Looks
import tv.own.owntv.ui.theme.OwnTVTheme
import tv.own.owntv.ui.theme.mpx
import java.time.Duration

/** The ready-made looks on a 1920×1080 TV, driven with the remote's keys. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w1920dp-h1080dp-land-mdpi")
open class LooksTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val names = listOf("City One", "City Two", "Metro Life", "Cinema Nord", "Cinema Classic", "Sport Arena", "Sport Plus", "Kids Planet", "Discover Wild", "World History", "Music Box", "News Now")
    private lateinit var db: OwnTVDatabase
    protected lateinit var settings: SettingsRepository
    protected val switcher get() = LookSwitcher(settings)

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
        settings = GlobalContext.get().get()
        LookOptions.load(app)
        val titles = listOf("The Harbour Mystery", "Kitchen Duel", "Attic Treasures", "Copper Sky", "A Train to Verona", "Evening Match", "Snooker Masters")
        val hour = 3_600_000L
        val start = System.currentTimeMillis() / hour * hour - 3 * hour
        runBlocking {
            db.profileDao().insert(ProfileEntity(id = 1, name = "P", avatarColor = 0))
            db.sourceDao().insert(SourceEntity(id = 1, name = "S", type = SourceType.M3U, url = "http://127.0.0.1:9/x"))
            db.sourceDao().link(ProfileSourceCrossRef(1, 1))
            db.categoryDao().insertAll(listOf("News", "Films", "Sport", "Kids").mapIndexed { i, n -> CategoryEntity(id = i + 1L, sourceId = 1, mediaType = MediaType.LIVE, name = n, remoteId = "$i") })
            db.channelDao().upsertAll(names.mapIndexed { i, n -> ChannelEntity(id = i + 1L, sourceId = 1, categoryId = i % 4 + 1L, name = n, streamUrl = "http://127.0.0.1:9/$i", epgChannelId = "ch$i", number = 101 + i, remoteId = "$i", sortOrder = i) })
            db.epgDao().upsertProgrammes(names.indices.flatMap { ch ->
                var at = start + ch * 7 * 60_000L
                (0 until 9).map { n ->
                    val length = (30 + (ch * 17 + n * 23) % 70) * 60_000L
                    EpgProgrammeEntity(sourceId = 1, epgChannelId = "ch$ch", startMs = at, stopMs = at + length, title = titles[(ch + n) % titles.size], description = "An inspector returns to the fishing town where she grew up when the keeper of the old lighthouse disappears.").also { at += length }
                }
            })
            GlobalContext.get().get<EpgSourceStore>().add("Guide", "http://127.0.0.1:9/g")
            settings.setActiveProfile(1)
        }
    }

    @After fun tearDown() { LookOptions.wear(null); LookOptions.useTopMenu(true); stopKoin(); db.close() }

    protected fun pass(ms: Long) = repeat((ms / 16).toInt().coerceAtLeast(1)) {
        Thread.sleep(3)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        rule.mainClock.advanceTimeBy(16)
    }

    protected fun focused(): String = rule.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString("/") ?: "?" }
    protected fun press(k: Key, times: Int = 1) = repeat(times) { (rule.onAllNodes(isFocused()).takeIf { it.fetchSemanticsNodes().isNotEmpty() } ?: rule.onAllNodes(androidx.compose.ui.test.isRoot()))[0].performKeyInput { keyDown(k); keyUp(k) }; pass(200) }
    private fun shows(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    protected fun show(content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val theme by settings.themeMode.collectAsState(ThemeMode.DARK)
            val accent by settings.customAccent.collectAsState("")
            val focus by settings.focusHighlight.collectAsState("")
            val fonts by settings.fontCustomization.collectAsState(tv.own.owntv.core.theme.FontCustomization())
            val background by settings.backgroundConfig.collectAsState(tv.own.owntv.core.theme.BackgroundConfig())
            CompositionLocalProvider(LocalDensity provides Density(1.8f, 1f), LocalBackground provides background) {
                OwnTVTheme(theme, AccentColor.AMBER, true, customAccent = accent, focusHighlight = focus, mainFontFamily = fonts.mainFamily, popupFontFamily = fonts.popupFamily) {
                    val a = tv.own.owntv.ui.theme.stageAccent.accent
                    Box(with(tv.own.owntv.ui.stage.StagePage) { Modifier.fillMaxSize().stagePageBounds() }.stageBackground(a)) { content() }
                }
            }
        }
        pass(1500)
    }

    @Composable protected fun Guide() = EpgScreen(
        modifier = Modifier.fillMaxSize().padding(start = if (LookOptions.topMenu) 0.dp else 84.mpx, top = if (LookOptions.topMenu) TopMenuReserve else 0.dp),
        onPlayChannel = { _, _, _ -> }, onPlayCatchup = { _, _ -> }, previewEnabled = false,
    )

    private fun all() = runBlocking {
        listOf(
            settings.themeMode.first(), settings.accent.first(), settings.customAccent.first(), settings.focusHighlight.first(), settings.liveLayout.first(),
            settings.vodLayout.first(), settings.navStyle.first(), settings.backgroundConfig.first(), settings.fontCustomization.first(), LookOptions.topMenu, LookOptions.colour,
        )
    }

    @Test fun `the user's own settings come back after trying every look`() = runBlocking {
        settings.setAccent(AccentColor.VIOLET)
        settings.setFocusHighlight("#FF00FF")
        settings.setVodLayout(SettingsRepository.VodLayout.SEPARATE)
        settings.setNavStyle(SettingsRepository.NavStyle.FLOATING)
        settings.setBackgroundStyle(tv.own.owntv.core.theme.BackgroundStyle.PLAIN)
        LookOptions.useTopMenu(false)
        val mine = all()
        Looks.all.forEach {
            switcher.apply(it)
            assertEquals(it, LookOptions.look)
            assertEquals(it.accentHex, settings.customAccent.first())
            assertEquals(it.topMenu, LookOptions.topMenu)
        }
        switcher.restoreOwn()
        assertNull(LookOptions.look)
        assertEquals(mine, all())
    }

    @Test fun `a page colour picked under a look is used, and the look's layout stays`() = runBlocking {
        switcher.apply(Looks.SlateGrid)
        LookOptions.chooseColour(tv.own.owntv.ui.theme.PageColour.CHARCOAL)
        assertNull(LookOptions.lookPalette)
        assertEquals(Looks.SlateGrid, LookOptions.look)
        LookOptions.chooseColour(tv.own.owntv.ui.theme.PageColour.ROYAL_BLUE)
    }

    @Test fun `every look has its own id and a colour that reads on its accent`() {
        assertEquals(Looks.all.size, Looks.all.map { it.id }.toSet().size)
        fun luminance(c: Long): Double = listOf(16 to 0.2126, 8 to 0.7152, 0 to 0.0722).sumOf { (shift, weight) ->
            val v = ((c shr shift) and 0xFF) / 255.0
            weight * if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        fun contrast(a: Long, b: Long): Double = listOf(luminance(a), luminance(b)).sorted().let { (low, high) -> (high + 0.05) / (low + 0.05) }
        fun rgb(c: androidx.compose.ui.graphics.Color) = c.toArgb().toLong() and 0xFFFFFF
        Looks.all.forEach { look ->
            assertTrue(look.id, contrast(look.accent, look.onAccent) >= 4.5)
            look.palette?.let { p ->
                listOf(p.text, p.muted, p.dim).forEach { ink -> assertTrue("${look.id} $ink", contrast(rgb(ink), rgb(p.page)) >= 4.5) }
            }
            look.guide?.let { g -> assertTrue(look.id, contrast(rgb(g.focus), rgb(g.focusInk)) >= 4.5) }
        }
    }

    @Test fun `the pop-up puts a look on with OK, and Back changes nothing`() {
        val open = androidx.compose.runtime.mutableStateOf(true)
        show { if (open.value) LooksPopup(onDismiss = { open.value = false }) }
        assertTrue(focused(), focused().contains("My own look"))
        press(Key.DirectionRight, 2)
        assertTrue(focused(), focused().contains("Slate Grid"))
        press(Key.DirectionDown)
        press(Key.DirectionUp)
        assertTrue(focused(), focused().contains("Slate Grid"))
        press(Key.DirectionCenter); pass(1500)
        assertEquals(Looks.SlateGrid, LookOptions.look)
        assertEquals(false, open.value)
        open.value = true; pass(500)
        assertTrue(focused(), focused().contains("Slate Grid"))
        press(Key.Back); pass(300)
        assertEquals(Looks.SlateGrid, LookOptions.look)
    }

    @Test fun `the groups beside the guide are reached with left, and OK shows that group`() {
        runBlocking { switcher.apply(Looks.SlateGrid) }
        show { Guide() }
        press(Key.DirectionDown)
        press(Key.DirectionLeft); pass(400)
        assertTrue(focused(), focused().contains("All channels"))
        repeat(12) { if (!focused().contains("Films")) press(Key.DirectionDown) }
        assertTrue(focused(), focused().contains("Films"))
        press(Key.DirectionCenter); pass(1500)
        assertTrue(shows("City Two"))
        assertTrue(!shows("Metro Life"))
    }

    protected var opened: String? = null

    @Composable protected fun Home() = HomeScreen(
        vm = koinViewModel<HomeViewModel>().also { it.refresh(1) }, movieVm = koinViewModel(), seriesVm = koinViewModel(),
        onPlayMovie = { _, _ -> }, onPlayEpisode = { _, _, _ -> }, onPlayChannel = { id, _ -> opened = "channel $id" }, onActivateTrending = { _, _ -> },
        onOpenMovie = {}, onOpenSeries = {}, onOpenTrendingSearch = {}, onChildFocused = {}, firstRowFocusRequester = first,
        tiles = if (LookOptions.look?.homeTiles == true) homeTileSections(setOf(MainSection.LIVE_TV, MainSection.MOVIES, MainSection.SERIES, MainSection.EPG)) else emptyList(),
        onOpenSection = { opened = it.name }, modifier = Modifier.fillMaxSize(),
    )
    private val first = androidx.compose.ui.focus.FocusRequester()

    protected fun showHome(watched: Boolean = true) {
        runBlocking {
            switcher.apply(Looks.BigTiles)
            if (watched) (1L..8L).forEach { db.historyDao().record(WatchHistoryEntity(profileId = 1, mediaType = MediaType.LIVE, itemId = it, watchedAt = 1_000_000 + it)) }
        }
        show { Home() }
        pass(1500)
        rule.runOnUiThread { first.requestFocus() }
        pass(400)
    }

    @Test fun `Big Tiles - the large buttons open their section, and the rows of Home follow below`() {
        showHome()
        assertTrue(focused(), focused().contains("Live TV"))
        press(Key.DirectionRight)
        assertTrue(focused(), focused().contains("Movies"))
        press(Key.DirectionCenter)
        assertEquals("MOVIES", opened)
        press(Key.DirectionRight); press(Key.DirectionCenter)
        assertEquals("SERIES", opened)
        press(Key.DirectionDown); press(Key.DirectionDown); pass(500)
        assertTrue(focused(), names.any { it in focused() })
        press(Key.DirectionCenter)
        assertTrue("$opened", opened!!.startsWith("channel"))
        press(Key.DirectionUp); press(Key.DirectionUp); pass(500)
        assertTrue(focused(), listOf("Live TV", "Movies", "Series").any { it in focused() })
    }

    @Test fun `Big Tiles - the buttons show and work with nothing watched yet`() {
        showHome(watched = false)
        assertTrue(focused(), focused().contains("Live TV"))
        press(Key.DirectionCenter)
        assertEquals("LIVE_TV", opened)
    }
}
