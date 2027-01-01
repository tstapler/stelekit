package dev.stapler.stelekit.ui

import arrow.core.getOrElse
import dev.stapler.stelekit.export.BulletListExporter
import dev.stapler.stelekit.export.ClipboardProvider
import dev.stapler.stelekit.export.ExportService
import dev.stapler.stelekit.export.HtmlExporter
import dev.stapler.stelekit.export.JsonExporter
import dev.stapler.stelekit.export.MarkdownExporter
import dev.stapler.stelekit.export.PlainTextExporter
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.model.Page
import dev.stapler.stelekit.model.PageUuid
import dev.stapler.stelekit.platform.STRIP_LINK_TRACKING_KEY
import dev.stapler.stelekit.platform.Settings
import dev.stapler.stelekit.platform.stripsLinkTracking
import dev.stapler.stelekit.repository.InMemoryBlockRepository
import dev.stapler.stelekit.repository.InMemoryPageRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock

class ShareExportCoordinatorTest {

    private class MapSettings : Settings {
        private val map = mutableMapOf<String, Any>()
        override fun getBoolean(key: String, defaultValue: Boolean) = map[key] as? Boolean ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) { map[key] = value }
        override fun getString(key: String, defaultValue: String) = map[key] as? String ?: defaultValue
        override fun putString(key: String, value: String) { map[key] = value }
        override fun containsKey(key: String) = map.containsKey(key)
    }

    private class RecordingClipboard : ClipboardProvider {
        var text: String? = null
        var html: String? = null
        override fun writeText(text: String) { this.text = text }
        override fun writeHtml(html: String, plainFallback: String) { this.html = html; this.text = plainFallback }
    }

    private val now = Clock.System.now()
    private val page = Page(uuid = PageUuid("p"), name = "P", createdAt = now, updatedAt = now)
    private val dirty = "https://a.com/x?utm_source=n&keep=1"
    private val blocks = listOf(
        Block(
            uuid = BlockUuid("b1"), pageUuid = PageUuid("p"), parentUuid = null,
            content = "see <$dirty>", level = 0, position = "a0", createdAt = now, updatedAt = now,
        )
    )

    private val clipboard = RecordingClipboard()
    private val pageRepo = InMemoryPageRepository()
    private val blockRepo = InMemoryBlockRepository()
    private val uiState = MutableStateFlow(AppState())
    private val coordinatorScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @BeforeTest
    fun installMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun removeMain() = Dispatchers.resetMain()

    private fun coordinator(settings: MapSettings = MapSettings()) = ShareExportCoordinator(
        exportService = ExportService(
            listOf(MarkdownExporter(), PlainTextExporter(), HtmlExporter(), JsonExporter(), BulletListExporter()),
            clipboard,
            blockRepo,
        ),
        notificationManager = null,
        pageRepository = pageRepo,
        blockRepository = blockRepo,
        blockStateManager = null,
        scope = coordinatorScope,
        uiState = uiState,
        stripsLinkTracking = { settings.stripsLinkTracking() },
    )

    @Test
    fun dialogSwitch_startsFromTheSetting_andAChangeLastsForOneShare() {
        for (setting in listOf(true, false)) {
            val settings = MapSettings().apply { putBoolean(STRIP_LINK_TRACKING_KEY, setting) }
            val c = coordinator(settings)

            c.showShareDialog()
            assertEquals(setting, uiState.value.shareStripTrackingParams, "opens at the setting")

            c.setStripTrackingParams(!setting)
            assertEquals(!setting, uiState.value.shareStripTrackingParams)
            assertEquals(setting, settings.stripsLinkTracking(), "the setting itself is untouched")

            c.hideShareDialog()
            c.showShareDialog()
            assertEquals(setting, uiState.value.shareStripTrackingParams, "the next share starts from the setting again")
        }
    }

    @Test
    fun switch_coversEveryFormat() = runTest {
        val c = coordinator()
        for (format in listOf("markdown", "plain-text", "html", "json", "bullet-list")) {
            for (strip in listOf(true, false)) {
                c.setStripTrackingParams(strip)
                val out = c.resolveExportContent(ShareScope.CurrentPage, page, blocks, emptySet(), format)
                    .getOrElse { error(it.message) }
                assertEquals(!strip, out.contains("utm_source"), "$format, switch $strip: $out")
            }
        }
    }

    @Test
    fun runningExport_keepsTheChoiceItStartedWith() = runTest {
        val c = coordinator()
        c.setStripTrackingParams(true)
        c.exportScopeToClipboard(ShareScope.PageAndLinks, page, blocks, emptySet(), "html")
        c.setStripTrackingParams(false)
        withContext(Dispatchers.Default) { withTimeout(10_000) { while (clipboard.text == null) delay(10) } }
        assertFalse(clipboard.html!!.contains("utm_source"), clipboard.html)
        assertFalse(clipboard.text!!.contains("utm_source"), clipboard.text)
    }

    @Test
    fun resolveExportContent_stripsOnlyWhenEnabled_forEveryScope() = runTest {
        val c = coordinator()
        val selected = setOf("b1")
        val day = LocalDate(2026, 1, 1)
        for (scope in ShareScope.entries - ShareScope.JournalRange) {
            c.setStripTrackingParams(false)
            val off = c.resolveExportContent(scope, page, blocks, selected, "markdown", day, day)
                .getOrElse { error(it.message) }
            c.setStripTrackingParams(true)
            val on = c.resolveExportContent(scope, page, blocks, selected, "markdown", day, day)
                .getOrElse { error(it.message) }
            assertFalse(on.contains("utm_source"), "$scope on: $on")
            assertTrue(off.contains("utm_source"), "$scope off: $off")
        }
    }

    @Test
    fun resolveExportContent_journalRange_errorsWithoutDatesOrJournalPages() = runTest {
        val c = coordinator()
        c.setStripTrackingParams(true)
        val day = LocalDate(2026, 1, 1)
        assertTrue(c.resolveExportContent(ShareScope.JournalRange, page, blocks, emptySet(), "markdown", day, day).isLeft())
        assertTrue(c.resolveExportContent(ShareScope.JournalRange, page, blocks, emptySet(), "markdown").isLeft())
    }

    @Test
    fun exportScopeToClipboard_stripsForCurrentPageSelectedBlocksAndLinks() = runTest {
        val c = coordinator()
        c.setStripTrackingParams(true)
        for (scope in listOf(ShareScope.CurrentPage, ShareScope.SelectedBlocks, ShareScope.PageAndLinks)) {
            for (format in listOf("markdown", "html")) {
                clipboard.text = null
                c.exportScopeToClipboard(scope, page, blocks, setOf("b1"), format)
                // onDone is posted to Dispatchers.Main (unpumped under Robolectric), so wait on the write itself.
                withContext(Dispatchers.Default) { withTimeout(10_000) { while (clipboard.text == null) delay(10) } }
                val written = clipboard.html ?: clipboard.text
                assertTrue(written != null && !written.contains("utm_source"), "$scope/$format: $written")
                assertEquals(false, written!!.isEmpty())
            }
        }
    }
}
