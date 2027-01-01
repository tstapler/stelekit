// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.state

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BlockUndoManagerTest {
    @Test
    fun undoAndRedo_should_StepThroughEntriesInOrder() = runTest {
        val log = mutableListOf<String>()
        val manager = BlockUndoManager(this, maxHistory = 2)
        for (n in 1..3) manager.record(undo = { log += "undo $n" }, redo = { log += "redo $n" })
        repeat(3) { manager.undo().join() }
        assertEquals(listOf("undo 3", "undo 2"), log, "the oldest is forgotten")
        assertFalse(manager.canUndo.value)
        manager.redo().join()
        assertEquals("redo 2", log.last())
        manager.record(undo = {}, redo = null)
        assertFalse(manager.canRedo.value, "a new edit ends the redo line")
        manager.undo().join()
        assertFalse(manager.canRedo.value, "it cannot be redone")
        assertTrue(manager.canUndo.value)
    }

    /** Typing records on the UI thread while structural edits record in the background. */
    @Test
    fun record_should_LoseNothing_When_CalledFromSeveralThreads() = runTest {
        val manager = BlockUndoManager(this, maxHistory = 10_000)
        var undone = 0
        withContext(Dispatchers.Default) {
            repeat(8) { launch { repeat(500) { manager.record(undo = { undone++ }) } } }
        }
        while (manager.canUndo.value) manager.undo().join()
        assertEquals(4_000, undone)
    }

    @Test
    fun undo_should_NotOfferARedo_When_SomethingWasRecordedMeanwhile() = runTest {
        val manager = BlockUndoManager(this)
        manager.record(undo = { manager.record(undo = {}, redo = {}) }, redo = {})
        manager.undo().join()
        assertFalse(manager.canRedo.value, "a redo would put the old text over the new")
        assertTrue(manager.canUndo.value)
    }

    @Test
    fun undo_should_GoByWhenEditsStarted_NotByWhenTheyWereDone() = runTest {
        val log = mutableListOf<String>()
        val manager = BlockUndoManager(this)
        val split = manager.reserve()
        manager.record(undo = { log += "typing" })
        val failed = manager.reserve()
        val undos = List(2) { manager.undo() }
        failed.close()
        testScheduler.runCurrent()
        assertEquals(listOf("typing"), log, "the split is still under way")
        split.record(undo = { log += "split" })
        undos.forEach { it.join() }
        assertEquals(listOf("typing", "split"), log)
        manager.reserve().close()
        assertFalse(manager.canUndo.value, "an edit that came to nothing leaves no step")
    }
}
