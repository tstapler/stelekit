package dev.stapler.stelekit

import org.junit.runner.RunWith
import org.junit.runners.Suite

/**
 * Bazel runs only the classes listed here; an IDE discovers them itself.
 * [AllAndroidAppUnitTestsCompletenessTest] fails when one is missing.
 */
@RunWith(Suite::class)
@Suite.SuiteClasses(
    dev.stapler.stelekit.AllAndroidAppUnitTestsCompletenessTest::class,
    dev.stapler.stelekit.BackupExclusionManifestTest::class,
    dev.stapler.stelekit.CaptureActivityTargetTest::class,
    dev.stapler.stelekit.CaptureActivityTest::class,
    dev.stapler.stelekit.CaptureShareReviewTest::class,
    dev.stapler.stelekit.CaptureShareTextTest::class,
    dev.stapler.stelekit.CaptureViewModelTest::class,
    dev.stapler.stelekit.ConsoleManifestConfigChangesTest::class,
    dev.stapler.stelekit.FirstOpenSmokeTest::class,
    dev.stapler.stelekit.MainActivityGitRepositoryWiringTest::class,
    dev.stapler.stelekit.MainActivityGitSetupDeepLinkTest::class,
    dev.stapler.stelekit.MeasurementDeviceFactoriesTest::class,
    dev.stapler.stelekit.auto.AudiobookAutoSettingsTest::class,
    dev.stapler.stelekit.auto.AudiobookNoteFormatterAndroidTest::class,
    dev.stapler.stelekit.auto.AudiobookNoteScreenCarTest::class,
    dev.stapler.stelekit.auto.AudiobookNoteScreenTest::class,
    dev.stapler.stelekit.auto.CarAudioRecorderTest::class,
    dev.stapler.stelekit.auto.MediaSessionObserverTest::class,
    dev.stapler.stelekit.auto.NoOpJournalServiceTest::class,
    dev.stapler.stelekit.auto.QuickTagScreenCarTest::class,
    dev.stapler.stelekit.auto.QuickTagScreenTest::class,
)
class AllAndroidAppUnitTests
