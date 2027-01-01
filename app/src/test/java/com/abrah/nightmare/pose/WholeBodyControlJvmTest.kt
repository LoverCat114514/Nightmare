package com.abrah.nightmare.pose

import com.abrah.nightmare.NODE_TYPES
import com.abrah.nightmare.SdSampler
import com.abrah.nightmare.SwapInputs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.FloatBuffer
import kotlin.math.ln

/**
 * ⭐ GitHub #214: DWPose reads a photo for the openpose ControlNet, every person in it, drawn as in training.
 *
 * ⚠ Pure JVM: the parts that need pixels (the reference drawing, the white-face skeleton) are in the Robolectric
 * test upstream; here the arithmetic of the finder, the crowd's choice and the knobs are checked without a device.
 */
class WholeBodyControlJvmTest {

    /** The finder's raw output with a box at ([cx], [cy]) of size [w] x [h], in the 640 input's pixels. */
    private fun FloatArray.put(cx: Float, cy: Float, w: Float, h: Float, person: Float, other: Float = 0f, stride: Int = 8) {
        val gx = (cx / stride).toInt(); val gy = (cy / stride).toInt()
        val before = when (stride) { 8 -> 0; 16 -> 80 * 80; else -> 80 * 80 + 40 * 40 }
        val o = (before + gy * (640 / stride) + gx) * 85
        this[o] = cx / stride - gx; this[o + 1] = cy / stride - gy; this[o + 2] = ln(w / stride); this[o + 3] = ln(h / stride)
        this[o + 4] = 1f; this[o + 5] = person; this[o + 6] = other
    }

    @Test
    fun everyPersonIsFoundOnceAndNothingElse() {
        val out = FloatArray((80 * 80 + 40 * 40 + 20 * 20) * 85)
        out.put(100f, 200f, 60f, 160f, 0.9f)
        out.put(108f, 200f, 60f, 160f, 0.8f)           // the same person, a cell further
        out.put(300f, 200f, 50f, 150f, 0.6f)
        out.put(200f, 60f, 40f, 40f, 0.05f, 0.95f)     // a bicycle
        out.put(350f, 380f, 20f, 40f, 0.2f)            // too unsure
        out.put(330f, 130f, 100f, 200f, 0.5f, stride = 16)
        out.put(200f, 330f, 300f, 150f, 0.4f, stride = 32)
        val found = PersonFinder.decode(FloatBuffer.wrap(out), 0.5f)
        assertEquals(listOf(0.9f, 0.6f, 0.5f, 0.4f), found.map { it.score })
        assertArrayEquals(floatArrayOf(100f, 510f, 700f, 810f), found[3].box, 0.5f)
        // ⭐ In the PICTURE's pixels: the input is half its size here.
        assertArrayEquals(floatArrayOf(140f, 240f, 260f, 560f), found[0].box, 0.5f)
    }

    @Test
    fun aCrowdReadsItsLargest() {
        val crowd = (11..40).map { PersonFinder.Person(floatArrayOf(0f, 0f, it.toFloat(), it.toFloat()), 0.5f) }
        val read = WholeBodyPose.largest(crowd)
        assertEquals(WholeBodyPose.MAX_PEOPLE, read.size)
        assertEquals(40f, read.first().box[2], 0f)
        assertEquals(3, WholeBodyPose.largest(crowd.take(3)).size)
        // ⚠ A speck: read, it would be the whole picture's pose once more.
        assertEquals(0, WholeBodyPose.largest(listOf(PersonFinder.Person(floatArrayOf(5f, 5f, 14f, 30f), 0.5f))).size)
    }

    /** ⭐ Nobody found: the whole picture is read, and kept only when it looks like a person. */
    @Test
    fun aWholePictureNeedsHalfABody() {
        fun joints(n: Int) = FloatArray(WholeBodyPose.POINTS * 3).also { p -> for (i in 0 until n) p[i * 3 + 2] = 0.6f; for (i in 30 until 80) p[i * 3 + 2] = 0.6f }
        assertTrue(WholeBodyPose.isSomebody(joints(9)))
        assertFalse(WholeBodyPose.isSomebody(joints(4)))
    }

    /** ⭐ Each Swap node offers the choice, and it starts on the body. */
    @Test
    fun everySwapNodeOffersTheChoice() {
        for (t in listOf(SdSampler.SD15_SWAP, SdSampler.SD15_SWAP_INPAINT, SdSampler.SDXL_SWAP)) {
            val w = NODE_TYPES.getValue(t.name).widgets.single { it.name == SdSampler.POSE_DETECTOR }
            assertEquals(SwapInputs.POSE_BODY, w.default)
        }
    }

    /** ⭐ The two detectors are told apart by name, and only openpose reads one. */
    @Test
    fun theTwoDetectorsAreNamedApart() {
        assertEquals(listOf(SwapInputs.POSE_BODY, SwapInputs.POSE_WHOLE), SwapInputs.POSE_DETECTORS)
        assertTrue(SwapInputs.POSE_DETECTORS.contains(SwapInputs.POSE_WHOLE))
        assertFalse(SwapInputs.POSE_DETECTORS.contains(SwapInputs.CANNY))
    }
}
