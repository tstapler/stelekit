// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.density

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import dev.stapler.stelekit.ui.theme.stelekitStaticSchemes
import kotlin.test.Test
import kotlin.test.assertEquals

private const val AA_TEXT = 4.5f

private fun contrast(a: Color, b: Color): Float {
    val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
    return (high + 0.05f) / (low + 0.05f)
}

/** Dense rows put more text on screen with less space around it, so every row colour pair must hold AA. */
class DensityContrastTest {
    @Test
    fun rowText_should_HaveAtLeast4_5ContrastRatio_When_EachStaticTheme() {
        val failing = stelekitStaticSchemes().flatMap { (theme, scheme) ->
            // BlockItem tints a selected row with primaryContainer at 0.3.
            val selected = scheme.primaryContainer.copy(alpha = 0.3f).compositeOver(scheme.background)
            listOf("plain" to scheme.background, "selected" to selected).flatMap { (row, behind) ->
                listOf("text" to scheme.onBackground, "muted" to scheme.onSurfaceVariant, "link" to scheme.primary)
                    .map { (name, colour) -> "$theme $row $name" to contrast(colour, behind) }
                    .filter { it.second < AA_TEXT }
            }
        }
        assertEquals(emptyList(), failing)
    }
}
