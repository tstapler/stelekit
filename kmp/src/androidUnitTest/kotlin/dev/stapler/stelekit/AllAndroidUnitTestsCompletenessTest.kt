package dev.stapler.stelekit

import java.io.File
import java.lang.reflect.Modifier
import java.util.jar.JarFile
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.Assume
import org.junit.runners.Suite

/** A test class left out of [AllAndroidUnitTests] passes under Bazel with zero cases. */
class AllAndroidUnitTestsCompletenessTest {

    private val location = File(AllAndroidUnitTests::class.java.protectionDomain.codeSource.location.toURI())

    private fun compiledClassNames(): List<String> {
        val entries = JarFile(location).use { jar -> jar.entries().asSequence().map { it.name }.toList() }
        // Under Bazel this is the deploy jar, so third-party classes are in it too.
        return entries.filter { it.endsWith(".class") && '$' !in it }
            .map { it.removeSuffix(".class").replace('/', '.').replace('\\', '.') }
            .filter { it.startsWith("dev.stapler.stelekit.") }
    }

    private fun isConcreteTestClass(name: String): Boolean {
        val cls = Class.forName(name, false, AllAndroidUnitTests::class.java.classLoader)
        return !Modifier.isAbstract(cls.modifiers) && cls.methods.any { it.isAnnotationPresent(org.junit.Test::class.java) }
    }

    @Test
    fun `every androidUnitTest class is registered in AllAndroidUnitTests`() {
        // Gradle's class directory also holds commonTest, which Bazel runs in other targets.
        Assume.assumeTrue(location.isFile)
        val compiled = compiledClassNames().filter(::isConcreteTestClass).toSet()
        val registered = AllAndroidUnitTests::class.java.getAnnotation(Suite.SuiteClasses::class.java)!!
            .value.map { it.java.name }.toSet()
        assertTrue(AllAndroidUnitTestsCompletenessTest::class.java.name in compiled, "the scan found nothing to check")
        val unlisted = (compiled - registered).sorted()
        assertTrue(unlisted.isEmpty(), "Add to AllAndroidUnitTests (Bazel skips them otherwise):\n" + unlisted.joinToString("\n"))
    }
}
