package dev.stapler.stelekit.ui

import arrow.core.Either
import arrow.core.right
import dev.stapler.stelekit.db.DatabaseWriteActor
import dev.stapler.stelekit.db.ExternalFileChange
import dev.stapler.stelekit.db.GraphLoaderPort
import dev.stapler.stelekit.db.GraphWriterPort
import dev.stapler.stelekit.db.WriteError
import dev.stapler.stelekit.db.sidecar.FakeFileSystem
import dev.stapler.stelekit.error.DomainError
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.EffectiveNotesPath
import dev.stapler.stelekit.model.FilePath
import dev.stapler.stelekit.model.Page
import dev.stapler.stelekit.model.PageName
import dev.stapler.stelekit.model.SectionId
import dev.stapler.stelekit.parsing.ParseMode
import dev.stapler.stelekit.platform.Settings
import dev.stapler.stelekit.repository.InMemoryBlockRepository
import dev.stapler.stelekit.repository.InMemoryPageRepository
import dev.stapler.stelekit.repository.InMemorySearchRepository
import dev.stapler.stelekit.vault.CryptoLayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** An encrypted graph must not be parsed before the vault is unlocked: its files would be read as ciphertext. */
class GraphLoadDeferredUntilUnlockTest {
    private class Prefs : Settings {
        private val store = mutableMapOf("onboardingCompleted" to "true")
        override fun getBoolean(key: String, defaultValue: Boolean) = store[key]?.toBoolean() ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) { store[key] = value.toString() }
        override fun getString(key: String, defaultValue: String) = store[key] ?: defaultValue
        override fun putString(key: String, value: String) { store[key] = value }
        override fun containsKey(key: String) = key in store
    }

    private class Loader : GraphLoaderPort {
        override fun setActivePageUuids(uuids: StateFlow<Set<String>>?) {}
        override fun setUnsavedPageUuids(uuids: StateFlow<Set<String>>?) {}
        override val externalFileChanges: SharedFlow<ExternalFileChange> = MutableSharedFlow()
        override val writeErrors: SharedFlow<WriteError> = MutableSharedFlow()
        override fun setCryptoLayer(layer: CryptoLayer?) {}
        override fun closeAndClearCryptoLayer() {}
        override suspend fun loadGraphProgressive(
            notesPath: EffectiveNotesPath,
            immediateJournalCount: Int,
            onProgress: (String) -> Unit,
            onPhase1Complete: () -> Unit,
            onFullyLoaded: () -> Unit,
        ) {}
        override suspend fun indexRemainingPages(onProgress: (String) -> Unit) {}
        override suspend fun loadPageByName(pageName: PageName): Page? = null
        override suspend fun loadFullPage(pageUuid: String, force: Boolean) {}
        override fun cancelBackgroundWork() {}
        override suspend fun parseAndSavePage(filePath: FilePath, content: String, mode: ParseMode, priority: DatabaseWriteActor.Priority) {}
    }

    private class Writer : GraphWriterPort {
        override fun setCryptoLayer(layer: CryptoLayer?) {}
        override fun closeAndClearCryptoLayer() {}
        override fun startAutoSave(debounceMs: Long) {}
        override fun stopAutoSave() {}
        override suspend fun flush() {}
        override suspend fun renamePage(page: Page, newName: String, graphPath: EffectiveNotesPath) = true
        override suspend fun savePage(page: Page, blocks: List<Block>, graphPath: EffectiveNotesPath): Either<DomainError, Unit> = Unit.right()
        override suspend fun deletePage(page: Page) = true
        override suspend fun movePageToSection(page: Page, newSectionId: SectionId, newPathPrefix: String): Either<DomainError, Page> =
            page.copy(sectionId = newSectionId).right()
    }

    private fun viewModel(deferred: Boolean) = StelekitViewModel(
        StelekitViewModelDependencies(
            fileSystem = FakeFileSystem(),
            pageRepository = InMemoryPageRepository(),
            blockRepository = InMemoryBlockRepository(),
            searchRepository = InMemorySearchRepository(),
            graphLoader = Loader(),
            graphWriter = Writer(),
            platformSettings = Prefs(),
            initialGraphPathProvider = { "/vault-graph" },
            graphLoadDeferred = { deferred },
            scope = CoroutineScope(Dispatchers.Default + SupervisorJob()),
        ),
    )

    private fun loadingStarted(vm: StelekitViewModel) = vm.uiState.value.statusMessage.contains("Loading graph from")

    @Test
    fun aLockedVaultGraph_isNotLoadedByTheConstructor() {
        assertFalse(loadingStarted(viewModel(deferred = true)))
    }

    @Test
    fun anUnencryptedGraph_isStillLoadedByTheConstructor() {
        assertTrue(loadingStarted(viewModel(deferred = false)))
    }

    @Test
    fun unlocking_loadsTheDeferredGraph() {
        val vm = viewModel(deferred = true)
        vm.loadGraphOnceUnlocked()
        assertTrue(loadingStarted(vm))
    }
}
