package dev.stapler.stelekit

import dev.stapler.stelekit.docs.DocRepoLocator
import org.junit.Test
import org.junit.runners.Suite
import java.io.File
import java.util.jar.JarFile
import kotlin.test.assertTrue

/**
 * Structural guard for the bug class documented atop [AllBusinessTests]: a new `*Test.kt` file
 * under `kmp/src/businessTest` compiles (the `srcs` glob picks it up) but silently never runs under
 * `bazel test //kmp:business_tests` unless it is also in [AllBusinessTests]'s `@Suite.SuiteClasses`.
 *
 * Two discovery paths, for the Bazel and the IDE runs of this test:
 *  1. **On-disk sources** (IDE, where [DocRepoLocator.repoRoot] resolves to a real path): walks
 *     `kmp/src/businessTest/kotlin` and builds each class name from its `package` line and filename.
 *  2. **Bazel** (`DocRepoLocator.repoRoot` throws, as the runfiles jar has no real file for its anchor):
 *     scans `java.class.path` for `*Test.class` files under `dev.stapler.stelekit` that carry a JUnit
 *     `@Test` method. Accurate because `//kmp:business_tests` is its own isolated `kt_jvm_test` target.
 *
 * Would have caught the 2026-09-14 regression (PR #327): 15 of 16 new relocation/storage-move
 * test classes were compiled but unregistered.
 */
class AllBusinessTestsCompletenessTest {

    @Test
    fun `every businessTest JUnit test class is registered in AllBusinessTests`() {
        val registered: Set<String> = AllBusinessTests::class.java
            .getAnnotation(Suite.SuiteClasses::class.java)
            .value
            .map { it.java.name }
            .toSet()
        assertTrue(registered.isNotEmpty(), "Could not read @Suite.SuiteClasses off AllBusinessTests")

        val discovered = discoverTestClasses()
        assertTrue(
            discovered.size >= registered.size / 2,
            "Test-class discovery only found ${discovered.size} candidates under " +
                "dev.stapler.stelekit, far fewer than the ${registered.size} already registered in " +
                "AllBusinessTests — the scan itself is likely broken (see discoverTestClasses in " +
                "AllBusinessTestsCompletenessTest.kt), which would make the completeness check below " +
                "a false pass rather than a real one."
        )

        val moved = MODULE_BUSINESS_TESTS.keys
        val twice = registered intersect moved
        assertTrue(
            twice.isEmpty(),
            "These classes run in a //kmp/modules:<module>_business_tests target AND in AllBusinessTests; " +
                "rerun scripts/kmp-module-tests-sync.py:\n  ${twice.sorted().joinToString("\n  ")}"
        )

        // From disk the moved classes are visible; under Bazel they are not on this target's classpath at all.
        val missing = discovered - registered - moved
        assertTrue(
            missing.isEmpty(),
            "The following businessTest classes compile under kmp/src/businessTest but are NOT " +
                "registered in AllBusinessTests's @Suite.SuiteClasses, so they silently never run " +
                "under `bazel test //kmp:business_tests`:\n  ${missing.sorted().joinToString("\n  ")}\n\n" +
                "Fix: add each class's import + `<ClassName>::class` entry to " +
                "kmp/src/businessTest/kotlin/dev/stapler/stelekit/AllBusinessTests.kt"
        )
    }

    private fun discoverTestClasses(): Set<String> =
        discoverFromRealSources() ?: discoverFromClasspath()

    /** Disk path (IDE runs): read every `.kt` file under `kmp/src/businessTest/kotlin` directly off disk.
     * Returns null if [DocRepoLocator.repoRoot] can't resolve a real filesystem path (the Bazel
     * case). */
    private fun discoverFromRealSources(): Set<String>? {
        val repoRoot = try {
            DocRepoLocator.repoRoot
        } catch (e: Throwable) {
            return null
        }
        val businessTestRoot = repoRoot.resolve("kmp/src/businessTest/kotlin")
        if (!businessTestRoot.isDirectory) return null

        return businessTestRoot.walkTopDown()
            .filter { it.isFile && it.name.endsWith("Test.kt") }
            .mapNotNull { file ->
                val text = file.readText()
                if (!Regex("""@Test\b""").containsMatchIn(text)) return@mapNotNull null
                val pkg = Regex("""^package\s+([\w.]+)""", RegexOption.MULTILINE)
                    .find(text)?.groupValues?.get(1)
                    ?: return@mapNotNull null
                "$pkg.${file.nameWithoutExtension}"
            }
            .toSet()
    }

    /** Bazel fallback: scan `java.class.path` for compiled `*Test.class` files under the
     * `dev.stapler.stelekit` package tree, loading each (without initializing, so no
     * static-initializer side effects) to
     * confirm it actually carries a JUnit `@Test`-annotated method. `kotlin.test.Test` is a JVM
     * typealias for `org.junit.Test` (via `kotlin-test-junit`), so this catches both annotation
     * spellings. `//kmp:business_tests` is its own isolated Bazel target, so only its classes show up. */
    private fun discoverFromClasspath(): Set<String> {
        val packageName = "dev.stapler.stelekit"
        val packagePath = packageName.replace('.', '/')
        val classLoader = javaClass.classLoader
        val candidateBinaryNames = mutableSetOf<String>()

        System.getProperty("java.class.path")
            .split(File.pathSeparatorChar)
            .filter { it.isNotBlank() }
            .map { File(it) }
            .forEach { entry ->
                when {
                    entry.isDirectory -> collectFromDirectory(entry, packagePath, packageName, candidateBinaryNames)
                    entry.isFile && entry.extension == "jar" -> collectFromJar(entry, packagePath, candidateBinaryNames)
                }
            }

        return candidateBinaryNames
            .filter { it.substringAfterLast('.').endsWith("Test") && '$' !in it }
            .filter { hasJUnitTestMethod(it, classLoader) }
            .toSet()
    }

    private fun collectFromDirectory(classpathRoot: File, packagePath: String, packageName: String, out: MutableSet<String>) {
        val packageDir = File(classpathRoot, packagePath)
        if (!packageDir.isDirectory) return
        packageDir.walkTopDown()
            .filter { it.isFile && it.extension == "class" }
            .forEach { file ->
                val relative = file.relativeTo(packageDir).path.removeSuffix(".class")
                out += packageName + "." + relative.replace(File.separatorChar, '.')
            }
    }

    private fun collectFromJar(jarFile: File, packagePath: String, out: MutableSet<String>) {
        runCatching {
            JarFile(jarFile).use { jar ->
                jar.entries().asSequence()
                    .filter { !it.isDirectory && it.name.startsWith("$packagePath/") && it.name.endsWith(".class") }
                    .forEach { entry -> out += entry.name.removeSuffix(".class").replace('/', '.') }
            }
        }
    }

    private fun hasJUnitTestMethod(binaryName: String, classLoader: ClassLoader): Boolean {
        val clazz = try {
            Class.forName(binaryName, false, classLoader)
        } catch (e: Throwable) {
            // A class that can't even be loaded/linked can't be a runnable test class either;
            // not a completeness-check false negative.
            return false
        }
        return runCatching {
            clazz.declaredMethods.any { it.isAnnotationPresent(Test::class.java) }
        }.getOrDefault(false)
    }
}
