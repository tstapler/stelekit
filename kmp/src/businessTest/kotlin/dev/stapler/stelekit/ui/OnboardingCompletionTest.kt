package dev.stapler.stelekit.ui

import dev.stapler.stelekit.model.GraphId
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class OnboardingCompletionTest {
    private fun run(previouslyActive: GraphId?, chosen: GraphId): List<String> {
        val calls = mutableListOf<String>()
        runBlocking {
            completeOnboardingWithGraph(
                path = "/notes",
                addGraph = { calls += "add"; chosen },
                activeGraphId = { previouslyActive },
                loadInPlace = { calls += "load:$it" },
                markOnboarded = { calls += "onboarded" },
                switchTo = { calls += "switch:${it.value}" },
            )
        }
        return calls
    }

    @Test
    fun aDifferentGraph_isNotLoadedIntoThePreviousGraphsDatabase() {
        assertEquals(listOf("add", "onboarded", "switch:new"), run(previouslyActive = GraphId("old"), chosen = GraphId("new")))
    }

    @Test
    fun noActiveGraph_isNotLoadedInPlaceEither() {
        assertEquals(listOf("add", "onboarded", "switch:new"), run(previouslyActive = null, chosen = GraphId("new")))
    }

    @Test
    fun repickingTheActiveGraph_loadsItInPlace_becauseNothingIsRecreated() {
        assertEquals(listOf("add", "load:/notes", "onboarded", "switch:same"), run(previouslyActive = GraphId("same"), chosen = GraphId("same")))
    }
}
