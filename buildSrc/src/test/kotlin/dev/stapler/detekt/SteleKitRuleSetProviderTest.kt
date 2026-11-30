package dev.stapler.detekt

import io.gitlab.arturbosch.detekt.api.Config
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * A rule that is written but not registered, or registered but not switched on in detekt.yml, is
 * skipped without any message. Paths default to the Gradle layout; Bazel passes them in.
 */
class SteleKitRuleSetProviderTest {

    private val rules = SteleKitRuleSetProvider().instance(Config.empty).rules

    private val sourceDir = File(System.getProperty("stelekit.rules.dir") ?: "src/main/kotlin/dev/stapler/detekt")

    private val config = File(System.getProperty("stelekit.detekt.yml") ?: "../kmp/config/detekt/detekt.yml")

    @Test
    fun `every rule source file is registered`() {
        val files = sourceDir.listFiles().orEmpty().map { it.name }
            .filter { it.endsWith("Rule.kt") }.map { it.removeSuffix(".kt") }.sorted()

        assertEquals(files, rules.map { it::class.java.simpleName }.sorted())
    }

    @Test
    fun `every registered rule is active in detekt yml and nothing else is listed`() {
        val section = config.readLines()
            .dropWhile { it != "stelekit:" }.drop(1)
            .takeWhile { it.isBlank() || it.startsWith(" ") || it.startsWith("#") }
        val active = section.withIndex()
            .filter { (_, line) -> line.matches(Regex("""  [A-Za-z]+:""")) }
            .filter { (i, _) -> section.getOrNull(i + 1)?.trim() == "active: true" }
            .map { (_, line) -> line.trim().removeSuffix(":") }

        assertEquals(rules.map { it.ruleId }.sorted(), active.sorted())
    }
}
