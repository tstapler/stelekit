package dev.stapler.stelekit

import org.junit.runner.RunWith
import org.junit.runners.Suite

/** The desktop screenshot classes Bazel runs in `//kmp/src/jvmTest/kotlin:jvm_screenshot_tests`. */
@RunWith(Suite::class)
@Suite.SuiteClasses(
    AllJvmScreenshotTestsCompletenessTest::class,
    dev.stapler.stelekit.ui.BottomNavScreenshotTest::class,
    dev.stapler.stelekit.ui.SectionBadgeScreenshotTest::class,
    dev.stapler.stelekit.ui.VoiceCaptureButtonScreenshotTest::class,
    dev.stapler.stelekit.ui.components.MermaidBlockScreenshotTest::class,
    dev.stapler.stelekit.ui.components.TableBlockScreenshotTest::class,
    dev.stapler.stelekit.ui.components.settings.LlmProviderListScreenScreenshotTest::class,
    dev.stapler.stelekit.ui.components.settings.VoiceCaptureSettingsScreenshotTest::class,
    dev.stapler.stelekit.ui.gallery.ComponentGalleryScreenshotTest::class,
    dev.stapler.stelekit.ui.screenshots.DemoGraphScreenshotTest::class,
    dev.stapler.stelekit.ui.screenshots.DesktopScreenshotTest::class,
    dev.stapler.stelekit.ui.screenshots.GitSetupScreenScreenshotTest::class,
    dev.stapler.stelekit.ui.screenshots.JournalsViewScreenshotTest::class,
    dev.stapler.stelekit.ui.screenshots.MobileScreenshotTest::class,
)
class AllJvmScreenshotTests
