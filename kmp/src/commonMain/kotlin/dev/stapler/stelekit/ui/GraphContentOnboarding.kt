// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.ui

import androidx.compose.runtime.Composable
import dev.stapler.stelekit.db.GraphManager
import dev.stapler.stelekit.model.GraphId
import dev.stapler.stelekit.platform.FileSystem
import dev.stapler.stelekit.ui.onboarding.Onboarding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Renders [GraphContent]'s first-launch onboarding flow (graph selection or demo). */
@Composable
internal fun GraphContentOnboarding(
    fileSystem: FileSystem,
    graphManager: GraphManager,
    viewModel: StelekitViewModel,
    scope: CoroutineScope,
) {
    Onboarding(
        fileSystem = fileSystem,
        onComplete = { viewModel.finishOnboarding() },
        onGraphSelect = { path ->
            scope.launch {
                completeOnboardingWithGraph(
                    path = path,
                    addGraph = { graphManager.addGraph(it) },
                    activeGraphId = { graphManager.getActiveGraphId() },
                    loadInPlace = viewModel::setGraphPath,
                    markOnboarded = { viewModel.setOnboardingCompleted(true) },
                    switchTo = { graphManager.switchGraph(it) },
                )
            }
        },
        onDemoSelect = {
            scope.launch {
                try {
                    val graphId = graphManager.addDemoGraph()
                    graphManager.switchGraph(graphId)
                    viewModel.setOnboardingCompleted(true)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    viewModel.sendSnackbar("Could not load demo content. Starting with an empty graph.")
                }
            }
        }
    )
}

/**
 * Registers the chosen folder and switches to it. A switch to a different graph recreates GraphContent, whose
 * new view model loads the folder from the registry, so the old view model must not load it into the
 * previous graph's database. Only a re-pick of the graph already active has no recreation to load it.
 */
internal suspend fun completeOnboardingWithGraph(
    path: String,
    addGraph: suspend (String) -> GraphId,
    activeGraphId: () -> GraphId?,
    loadInPlace: (String) -> Unit,
    markOnboarded: () -> Unit,
    switchTo: (GraphId) -> Unit,
) {
    val graphId = addGraph(path)
    if (graphId == activeGraphId()) loadInPlace(path)
    markOnboarded()
    switchTo(graphId)
}
