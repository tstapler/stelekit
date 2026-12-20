@file:OptIn(InternalResourceApi::class)

package stelekit.kmp.generated.resources

import kotlin.OptIn
import kotlin.String
import kotlin.collections.MutableMap
import org.jetbrains.compose.resources.FontResource
import org.jetbrains.compose.resources.InternalResourceApi
import org.jetbrains.compose.resources.ResourceContentHash
import org.jetbrains.compose.resources.ResourceItem

private const val MD: String = "composeResources/stelekit.kmp.generated.resources/"

@delegate:ResourceContentHash(-2_102_739_180)
internal val Res.font.sketch_code: FontResource by lazy {
      FontResource("font:sketch_code", setOf(
        ResourceItem(setOf(), "${MD}font/sketch_code.otf", -1, -1),
      ))
    }

@delegate:ResourceContentHash(-1_323_150_315)
internal val Res.font.sketch_hand_drawn: FontResource by lazy {
      FontResource("font:sketch_hand_drawn", setOf(
        ResourceItem(setOf(), "${MD}font/sketch_hand_drawn.ttf", -1, -1),
      ))
    }

@delegate:ResourceContentHash(-702_911_689)
internal val Res.font.sketch_normal: FontResource by lazy {
      FontResource("font:sketch_normal", setOf(
        ResourceItem(setOf(), "${MD}font/sketch_normal.otf", -1, -1),
      ))
    }

@InternalResourceApi
internal fun _collectCommonMainFont0Resources(map: MutableMap<String, FontResource>) {
  map.put("sketch_code", Res.font.sketch_code)
  map.put("sketch_hand_drawn", Res.font.sketch_hand_drawn)
  map.put("sketch_normal", Res.font.sketch_normal)
}
