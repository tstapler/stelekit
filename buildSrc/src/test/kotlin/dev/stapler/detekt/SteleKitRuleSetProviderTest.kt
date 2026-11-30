package dev.stapler.detekt

import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.RuleSetProvider
import java.io.File
import java.util.ServiceLoader
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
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
    fun `every Rule class in the sources is registered`() {
        // By declaration, not file name: a rule may share a file or sit in a subdirectory.
        val declared = sourceDir.walkTopDown().filter { it.extension == "kt" }
            .flatMap { file ->
                // Starts at the beginning of a line (not in a comment) and never runs into a later class.
                Regex("""(?m)^(?:(?:internal|public|open) )*class\s+(\w+)(?:(?!\bclass\b)[^{}])*?:\s*Rule\(""")
                    .findAll(file.readText()).map { it.groupValues[1] }
            }
            .sorted().toList()

        assertEquals(declared, rules.map { it::class.java.simpleName }.sorted())
    }

    @Test
    fun `the provider is registered as a service, which is how detekt finds it`() {
        val loaded = ServiceLoader.load(RuleSetProvider::class.java).map { it::class.java }

        assertTrue(SteleKitRuleSetProvider::class.java in loaded, "loaded: $loaded")
    }

    @Test
    fun `every registered rule is active in detekt yml and nothing else is listed`() {
        val section = config.readLines()
            .dropWhile { it != "stelekit:" }.drop(1)
            .takeWhile { it.isBlank() || it.startsWith(" ") || it.startsWith("#") }
        assertTrue("  active: true" in section, "the whole stelekit rule set is switched off")
        val active = section.withIndex()
            .filter { (_, line) -> line.matches(Regex("""  [A-Za-z]+:""")) }
            .filter { (i, _) -> section.getOrNull(i + 1)?.trim() == "active: true" }
            .map { (_, line) -> line.trim().removeSuffix(":") }

        assertEquals(rules.map { it.ruleId }.sorted(), active.sorted())
    }
}
