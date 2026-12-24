package com.abrah.nightmare.canvas

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.abrah.nightmare.Graph
import com.abrah.nightmare.Node
import com.abrah.nightmare.npu.WanA14Node
import com.abrah.nightmare.npu.WanVideoNode
import com.abrah.nightmare.sources
import com.abrah.nightmare.ui.BesideAnchor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ Pure JVM cases for upstream 1.6.459's compact option rows: the Wan text-to-video hint rule and the bubble's
 * placement (the Robolectric OptionRowsTest cannot start on an arm64 build machine).
 */
class OptionRowsJvmTest {

    private fun graph(vararg inputs: Pair<String, String>, type: String = WanVideoNode.name) = Graph(
        listOf(Node("prompt", "core.prompt"), Node("photo", "core.image"), Node("video", type, inputs = sources(*inputs))),
    )

    /** ⭐ GitHub #203: only Wan's TEXT to video asks for the background and the light. */
    @Test
    fun theWanPromptHintIsForTextToVideoOnly() {
        assertTrue(feedsWanTextToVideo(graph("prompt" to "prompt"), "prompt"))
        assertFalse(feedsWanTextToVideo(graph("prompt" to "prompt", "image" to "photo"), "prompt"))
        assertFalse(feedsWanTextToVideo(graph("prompt" to "prompt", type = WanA14Node.name), "prompt"))
        assertFalse("not the prompt node", feedsWanTextToVideo(graph("prompt" to "prompt"), "video"))
    }

    /** ⭐ The bubble is whole on the screen wherever its (i) is. */
    @Test
    fun theBubbleNeverLeavesTheScreen() {
        val at = BesideAnchor(margin = 12)
        val win = IntSize(320, 600)
        val size = IntSize(280, 200)
        for (x in listOf(0, 150, 300)) for (y in listOf(0, 300, 580)) {
            val a = IntRect(x, y, x + 20, y + 20)
            val p = at.calculatePosition(a, win, LayoutDirection.Ltr, size)
            assertTrue("$a: $p", p.x >= 12 && p.x + size.width <= win.width - 12 && p.y >= 0 && p.y + size.height <= win.height)
            assertTrue("$a covered by $p", p.y >= a.bottom || p.y + size.height <= a.top)
        }
        assertEquals(12, at.calculatePosition(IntRect(0, 0, 20, 20), win, LayoutDirection.Ltr, size).x)
    }

    /** ⭐ Under the (i) when there is room, over it when there is not. */
    @Test
    fun theBubbleOpensUnderAndFlipsOverAtTheBottom() {
        val at = BesideAnchor(margin = 12)
        val win = IntSize(400, 600)
        val size = IntSize(200, 150)
        val top = at.calculatePosition(IntRect(100, 100, 120, 120), win, LayoutDirection.Ltr, size)
        assertTrue("$top", top.y >= 120)
        val bottom = at.calculatePosition(IntRect(100, 550, 120, 570), win, LayoutDirection.Ltr, size)
        assertTrue("$bottom", bottom.y + size.height <= 550)
    }
}
