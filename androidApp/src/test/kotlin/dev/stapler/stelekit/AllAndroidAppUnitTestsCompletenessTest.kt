package dev.stapler.stelekit

import java.io.File
import java.lang.reflect.Modifier
import java.util.jar.JarFile
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.Assume
import org.junit.runners.Suite

/** A test class left out of [AllAndroidAppUnitTests] passes under Bazel with zero cases. */
class AllAndroidAppUnitTestsCompletenessTest {

    private val location = File(AllAndroidAppUnitTests::class.java.protectionDomain.codeSource.location.toURI())

    private fun compiledClassNames(): List<String> {
        val entries = JarFile(location).use { jar -> jar.entries().asSequence().map { it.name }.toList() }
        // Under Bazel this is the deploy jar, so third-party classes are in it too.
        return entries.filter { it.endsWith(".class") }
            .map { it.removeSuffix(".class").replace('/', '.').replace('\\', '.') }
            .filter { it.startsWith("dev.stapler.stelekit.") }
    }

    private fun isConcreteTestClass(name: String): Boolean {
        val cls = Class.forName(name, false, AllAndroidAppUnitTests::class.java.classLoader)
        return !Modifier.isAbstract(cls.modifiers) && cls.methods.any { it.isAnnotationPresent(org.junit.Test::class.java) }
    }

    @Test
    fun `every androidApp test class is registered in AllAndroidAppUnitTests`() {
        // An IDE run's class directory is not a jar; the check only applies to the Bazel deploy jar.
        // Bazel sets TEST_TARGET; there the classpath must be a jar, or this check would pass by skipping.
        if (System.getenv("TEST_TARGET") != null) assertTrue(location.isFile, "expected a jar, got $location")
        Assume.assumeTrue(location.isFile)
        val compiled = compiledClassNames().filter(::isConcreteTestClass).toSet()
        val registered = AllAndroidAppUnitTests::class.java.getAnnotation(Suite.SuiteClasses::class.java)!!
            .value.map { it.java.name }.toSet()
        assertTrue(AllAndroidAppUnitTestsCompletenessTest::class.java.name in compiled, "the scan found nothing to check")
        val unlisted = (compiled - registered).sorted()
        assertTrue(unlisted.isEmpty(), "Add to AllAndroidAppUnitTests (Bazel skips them otherwise):\n" + unlisted.joinToString("\n"))
    }
}
