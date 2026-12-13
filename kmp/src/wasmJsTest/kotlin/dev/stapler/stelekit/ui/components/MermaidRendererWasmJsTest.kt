// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** REQ-1 (wasmJs) — exercises the real `mermaid` npm package in-browser via `//kmp:web_test_bundle`. */
class MermaidRendererWasmJsTest {

    @Test
    fun renderMermaid_should_returnRenderedSvg_when_pieChartSourceValid() = runTest {
        val key = MermaidRenderKey(
            sourceText = "pie title Pets\n  \"Dogs\" : 5",
            theme = ThemeFingerprint(isLight = true, colorHash = 0),
            widthPx = 400,
        )

        val result = renderMermaid(key)

        val rendered = assertIs<MermaidRenderResult.Rendered>(result, "render result: $result")
        assertTrue(rendered.svg.contains("<svg"), "expected rendered output to contain an <svg> element")
    }

    // Architecture diagrams lay out with cytoscape-fcose, which needs its own nested copy of cose-base:
    // a bundler that resolves the hoisted version breaks only this diagram type.
    @Test
    fun renderMermaid_should_returnRenderedSvg_when_architectureDiagramValid() = runTest {
        val key = MermaidRenderKey(
            sourceText = """
                architecture-beta
                    group api(cloud)[API]
                    service db(database)[Database] in api
                    service server(server)[Server] in api
                    db:L -- R:server
            """.trimIndent(),
            theme = ThemeFingerprint(isLight = true, colorHash = 0),
            widthPx = 400,
        )

        val result = renderMermaid(key)

        val rendered = assertIs<MermaidRenderResult.Rendered>(result, "render result: $result")
        assertTrue(rendered.svg.contains("Database"), "expected the service label in the SVG")
    }
}
