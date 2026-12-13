package dev.stapler.stelekit.desktop

import kotlin.test.Test
import kotlin.test.assertTrue

/** The packaged desktop app reads these from its classpath; a build that drops them still compiles and starts. */
class DesktopBundledResourcesTest {
    @Test
    fun theJar_should_CarryTheSketchFontsAndLibsql_When_Built() {
        val base = "composeResources/stelekit.kmp.generated.resources"
        val expected = listOf("sketch_hand_drawn.ttf", "sketch_normal.otf", "sketch_code.otf").map { "$base/font/$it" } +
            listOf("Kalam", "SourceCodePro", "SourceSans3").map { "$base/files/font-licenses/OFL-$it.txt" } +
            listOf("linux-x86_64", "linux-aarch64").map { "native/$it/libstelekit_libsql.so" }
        val missing = expected.filter { javaClass.classLoader.getResource(it) == null }
        assertTrue(missing.isEmpty(), "missing from the classpath: $missing")
    }

    @Test
    fun theClasspath_should_HaveNoAndroidVariants_When_Resolved() {
        val android = listOf(
            "kotlinx/coroutines/android/AndroidDispatcherFactory.class",
            "androidx/compose/ui/platform/AndroidComposeView.class",
            "androidx/compose/material/ripple/AndroidRippleNode.class",
            "androidx/core/app/ActivityCompat.class",
            "androidx/activity/ComponentActivity.class",
            "androidx/window/layout/WindowMetrics.class",
        ).filter { javaClass.classLoader.getResource(it) != null }
        assertTrue(android.isEmpty(), "Android artifacts on the desktop classpath (check @maven_desktop): $android")
    }
}
