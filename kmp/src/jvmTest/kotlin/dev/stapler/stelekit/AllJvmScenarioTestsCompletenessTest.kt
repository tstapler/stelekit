package dev.stapler.stelekit

import java.io.File
import java.util.jar.JarFile
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.Assume
import org.junit.runners.Suite

/** A test class compiled into `jvm_scenario_tests` but left out of [AllJvmScenarioTests] would silently never run. */
class AllJvmScenarioTestsCompletenessTest {

    private val location = File(AllJvmScenarioTests::class.java.protectionDomain.codeSource.location.toURI())

    @Test
    fun `every scenario test class is registered in AllJvmScenarioTests`() {
        // An IDE run uses an unpacked directory shared with the rest of jvmTest; only the Bazel jar is comparable.
        Assume.assumeTrue(location.isFile)
        val testClasses = JarFile(location).use { jar -> jar.entries().asSequence().map { it.name }.toList() }
            .filter { it.endsWith(".class") && '$' !in it }
            .map { it.removeSuffix(".class").replace('/', '.') }
            .filter { name ->
                val cls = try {
                    Class.forName(name, false, AllJvmScenarioTests::class.java.classLoader)
                } catch (_: LinkageError) {
                    return@filter false
                }
                !java.lang.reflect.Modifier.isAbstract(cls.modifiers) &&
                    cls.methods.any { it.isAnnotationPresent(org.junit.Test::class.java) }
            }
            .toSet()
        assertTrue(AllJvmScenarioTestsCompletenessTest::class.java.name in testClasses, "scan found ${testClasses.size} classes")
        val registered = AllJvmScenarioTests::class.java.getAnnotation(Suite.SuiteClasses::class.java).value.map { it.java.name }
        val unlisted = (testClasses - registered.toSet()).sorted()
        assertTrue(unlisted.isEmpty(), "Add to AllJvmScenarioTests @Suite.SuiteClasses:\n" + unlisted.joinToString("\n"))
    }
}
