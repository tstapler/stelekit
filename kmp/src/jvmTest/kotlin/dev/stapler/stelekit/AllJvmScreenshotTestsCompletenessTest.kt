package dev.stapler.stelekit

import java.io.File
import java.lang.reflect.Modifier
import java.util.jar.JarFile
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Assume
import org.junit.runners.Suite

/** A screenshot class missing from [AllJvmScreenshotTests] would pass silently under Bazel with zero cases. */
class AllJvmScreenshotTestsCompletenessTest {

    private val location = File(AllJvmScreenshotTests::class.java.protectionDomain.codeSource.location.toURI())

    private fun hasTests(name: String): Boolean {
        val cls = Class.forName(name, false, javaClass.classLoader)
        return !Modifier.isAbstract(cls.modifiers) && cls.methods.any { it.isAnnotationPresent(org.junit.Test::class.java) }
    }

    @Test
    fun `every compiled screenshot test class is in the suite`() {
        // An IDE run compiles all of jvmTest into one directory and discovers classes itself.
        Assume.assumeTrue(location.isFile)
        val compiled = JarFile(location).use { jar -> jar.entries().asSequence().map { it.name }.toList() }
            .filter { it.endsWith(".class") && '$' !in it }
            .map { it.removeSuffix(".class").replace('/', '.') }
            .filter { it != javaClass.name && hasTests(it) }
            .toSortedSet()
        val listed = AllJvmScreenshotTests::class.java.getAnnotation(Suite.SuiteClasses::class.java).value
            .map { it.java.name }
            .filterNot { it == javaClass.name }
            .toSortedSet()
        assertEquals(compiled, listed)
    }
}
