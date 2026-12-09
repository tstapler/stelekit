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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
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
        val loads = java.util.concurrent.atomic.AtomicInteger()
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
        ) { loads.incrementAndGet() }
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

    private val loader = Loader()

    private fun viewModel(deferred: Boolean) = StelekitViewModel(
        StelekitViewModelDependencies(
            fileSystem = FakeFileSystem(),
            pageRepository = InMemoryPageRepository(),
            blockRepository = InMemoryBlockRepository(),
            searchRepository = InMemorySearchRepository(),
            graphLoader = loader,
            graphWriter = Writer(),
            platformSettings = Prefs(),
            initialGraphPathProvider = { "/vault-graph" },
            graphLoadDeferred = { deferred },
            scope = CoroutineScope(Dispatchers.Default + SupervisorJob()),
        ),
    )

    private suspend fun loaded(): Boolean = withTimeoutOrNull(3_000) { while (loader.loads.get() == 0) yield(); true } ?: false

    @Test
    fun aLockedVaultGraph_isNotLoadedByTheConstructor() = runBlocking {
        viewModel(deferred = true)
        assertFalse(loaded(), "ciphertext was parsed before unlock")
    }

    @Test
    fun anUnencryptedGraph_isStillLoadedByTheConstructor() = runBlocking {
        viewModel(deferred = false)
        assertTrue(loaded())
    }

    @Test
    fun finishingOnboarding_doesNotLoadALockedVaultGraphEither() = runBlocking {
        viewModel(deferred = true).finishOnboarding()
        assertFalse(loaded(), "finishOnboarding bypassed the deferral")
    }

    @Test
    fun unlocking_loadsTheDeferredGraph() = runBlocking {
        viewModel(deferred = true).loadGraphOnceUnlocked()
        assertTrue(loaded())
    }
}
