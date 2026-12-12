package dev.stapler.stelekit.codegen

import java.io.File
import kotlin.system.exitProcess

/** Usage: generate REPO_ROOT OUT_DIR. OUT_DIR mirrors the repository paths of the checked-in copies. */
fun main(args: Array<String>) {
    // The SQLDelight compiler's IntelliJ environment leaves non-daemon threads behind, so exit
    // explicitly on both paths or a failure hangs.
    try {
        generate(args)
    } catch (e: Throwable) {
        e.printStackTrace()
        exitProcess(1)
    }
    exitProcess(0)
}

private fun generate(args: Array<String>) {
    require(args.size == 2) { "usage: generate REPO_ROOT OUT_DIR" }
    val repo = File(args[0]).absoluteFile
    val out = File(args[1]).absoluteFile
    val commonMain = repo.resolve("kmp/src/commonMain")

    // Database names, packages and source dirs are fixed here (SteleDatabase in commonMain/sqldelight).
    generateSqlDelight(
        "SteleDatabase", commonMain.resolve("sqldelight"), out.resolve("kmp/src/generated/sqldelight"),
    )
    generateSqlDelight(
        "TelemetryDatabase", commonMain.resolve("sqldelightTelemetry"),
        out.resolve("kmp/src/generated/sqldelight-telemetry"),
    )
    ComposeResourcesGen.generate(
        commonMain.resolve("composeResources"), out.resolve("kmp/src/generated/compose-resources"),
    )
    generateDemoFileSystem(
        commonMain.resolve("resources/demo-graph"),
        out.resolve("kmp/src/commonMain/kotlin/dev/stapler/stelekit/platform/DemoFileSystem.kt"),
    )
}
