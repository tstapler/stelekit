package dev.stapler.detekt

import io.gitlab.arturbosch.detekt.test.compileAndLint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SaveBlockWithCopyRuleTest {

    private val rule = SaveBlockWithCopyRule()

    // compileAndLint needs code that compiles, so each case declares the shapes it calls.
    private fun lint(body: String) = rule.compileAndLint(
        """
        data class Block(val uuid: String, val content: String, val properties: String, val parentUuid: String, val level: Int)

        class Repo {
            fun saveBlock(block: Block) = Unit
            fun saveBlock(block: Block, other: Int) = Unit
            fun updateBlock(block: Block) = Unit
        }

        fun edit(repo: Repo, block: Block) {
            $body
        }
        """.trimIndent()
    )

    @Test
    fun `flags a content-only copy and suggests the content update`() {
        val findings = lint("""repo.saveBlock(block.copy(content = "x"))""")
        assertEquals(1, findings.size)
        assertTrue(findings[0].message.contains("updateBlockContentOnly(uuid, content)"))
    }

    @Test
    fun `flags a properties-only copy and suggests the properties update`() {
        val findings = lint("""repo.saveBlock(block.copy(properties = "x"))""")
        assertEquals(1, findings.size)
        assertTrue(findings[0].message.contains("updateBlockPropertiesOnly(uuid, properties)"))
    }

    @Test
    fun `flags a copy that changes content and properties`() {
        val findings = lint("""repo.saveBlock(block.copy(content = "x", properties = "y"))""")
        assertEquals(1, findings.size)
        assertTrue(findings[0].message.contains("instead of a full saveBlock()"))
    }

    @Test
    fun `flags a bare copy call inside a receiver block`() {
        assertEquals(1, lint("""with(block) { repo.saveBlock(copy(content = "x")) }""").size)
    }

    @Test
    fun `allows a copy that moves the block`() {
        assertEquals(0, lint("""repo.saveBlock(block.copy(content = "x", parentUuid = "p"))""").size)
        assertEquals(0, lint("""repo.saveBlock(block.copy(level = 2))""").size)
    }

    @Test
    fun `allows positional copies, plain saves and other calls`() {
        assertEquals(0, lint("""repo.saveBlock(block.copy("u", "c", "p", "q", 1))""").size)
        assertEquals(0, lint("""repo.saveBlock(block)""").size)
        assertEquals(0, lint("""repo.updateBlock(block.copy(content = "x"))""").size)
        assertEquals(0, lint("""repo.saveBlock(block.copy(content = "x"), 1)""").size)
    }
}
