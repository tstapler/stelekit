// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.stapler.stelekit.db.DriverFactory
import dev.stapler.stelekit.db.GraphLoader
import dev.stapler.stelekit.db.GraphManager
import dev.stapler.stelekit.db.GraphWriter
import dev.stapler.stelekit.platform.FileSystem
import dev.stapler.stelekit.platform.Settings
import dev.stapler.stelekit.repository.GraphBackend
import dev.stapler.stelekit.repository.InMemoryBlockRepository
import dev.stapler.stelekit.repository.InMemoryPageRepository
import dev.stapler.stelekit.repository.InMemorySearchRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** First run: finishing onboarding without picking a folder must load the graph, not leave the startup spinner up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w411dp-h891dp")
class OnboardingFinishLoadsGraphTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private class MapSettings : Settings {
        private val values = mutableMapOf<String, Any>()
        override fun getBoolean(key: String, defaultValue: Boolean) = values[key] as? Boolean ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) { values[key] = value }
        override fun getString(key: String, defaultValue: String) = values[key] as? String ?: defaultValue
        override fun putString(key: String, value: String) { values[key] = value }
        override fun containsKey(key: String) = key in values
    }

    private class EmptyGraphFileSystem : FileSystem {
        override fun getDefaultGraphPath() = "/fake/graph"
        override fun expandTilde(path: String) = path
        override fun readFile(path: String): String? = null
        override fun writeFile(path: String, content: String) = true
        override fun listFiles(path: String): List<String> = emptyList()
        override fun listDirectories(path: String): List<String> = emptyList()
        override fun fileExists(path: String) = false
        override fun directoryExists(path: String) = true
        override fun createDirectory(path: String) = true
        override fun deleteFile(path: String) = true
        override fun pickDirectory(): String? = null
        override fun getLastModifiedTime(path: String): Long? = null
    }

    private val vmScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun cancelScope() = vmScope.cancel()

    @Test
    fun `finishing onboarding without choosing a folder loads the current graph`() {
        DriverFactory.setContext(ApplicationProvider.getApplicationContext())
        val fileSystem = EmptyGraphFileSystem()
        val settings = MapSettings()
        val pages = InMemoryPageRepository()
        val blocks = InMemoryBlockRepository()
        val manager = GraphManager(settings, DriverFactory(), fileSystem, defaultBackend = GraphBackend.IN_MEMORY)
        val viewModel = StelekitViewModel(
            StelekitViewModelDependencies(
                fileSystem = fileSystem,
                pageRepository = pages,
                blockRepository = blocks,
                searchRepository = InMemorySearchRepository(pages, blocks),
                graphLoader = GraphLoader(fileSystem, pages, blocks),
                graphWriter = GraphWriter(fileSystem),
                platformSettings = settings,
                scope = vmScope,
                initialGraphPathProvider = { "/fake/graph" },
            )
        )
        composeTestRule.setContent {
            MaterialTheme { GraphContentOnboarding(fileSystem, manager, viewModel, rememberCoroutineScope()) }
        }

        composeTestRule.onNodeWithText("Next").performClick()
        composeTestRule.onNodeWithText("Next").performClick()
        composeTestRule.onNodeWithText("Get Started").performClick()

        composeTestRule.waitUntil(timeoutMillis = 10_000) { !viewModel.uiState.value.isLoading }
    }
}
