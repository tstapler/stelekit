package dev.stapler.stelekit

import dev.stapler.stelekit.sketch.v2.ArchitectureScenarioTest
import dev.stapler.stelekit.sketch.v2.DeterminismSpikeJvmTest
import dev.stapler.stelekit.sketch.v2.LargeSceneDegradationTest
import dev.stapler.stelekit.sketch.v2.ParityV1SuiteTest
import dev.stapler.stelekit.sketch.v2.RenderedSliceScenarioTest
import dev.stapler.stelekit.sketch.v2.ToolsEndToEndTest
import dev.stapler.stelekit.sketch.v2.WiringV2DesktopEntryPointTest
import dev.stapler.stelekit.ui.sketch.v2.SketchExportRunnerPngTest
import org.junit.runner.RunWith
import org.junit.runners.Suite

/** jvmTest classes that drive commonTest/businessTest fixtures (`//kmp/src/jvmTest/kotlin:jvm_scenario_tests`). */
@RunWith(Suite::class)
@Suite.SuiteClasses(
    AllJvmScenarioTestsCompletenessTest::class,
    ArchitectureScenarioTest::class,
    DeterminismSpikeJvmTest::class,
    LargeSceneDegradationTest::class,
    ParityV1SuiteTest::class,
    RenderedSliceScenarioTest::class,
    ToolsEndToEndTest::class,
    WiringV2DesktopEntryPointTest::class,
    SketchExportRunnerPngTest::class,
)
class AllJvmScenarioTests
