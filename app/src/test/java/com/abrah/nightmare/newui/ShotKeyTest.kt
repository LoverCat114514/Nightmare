package com.abrah.nightmare.newui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import com.abrah.nightmare.newui.core.Shot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.io.File

/**
 * ⭐ The history strip keys its rows by [Shot.key]. A raw render and its post-processed product
 * share one engine file, so a path-only key repeated and crashed LazyRow with "Key … was already
 * used" (reported 2026-12-20). Every instance must therefore be distinct and stable.
 */
class ShotKeyTest {

    private object Pic : ImageBitmap {
        override val width = 4
        override val height = 4
        override val colorSpace = ColorSpaces.Srgb
        override val hasAlpha = false
        override val config = ImageBitmapConfig.Argb8888
        override fun readPixels(
            buffer: IntArray, startX: Int, startY: Int,
            width: Int, height: Int, bufferOffset: Int, stride: Int,
        ) = Unit
        override fun prepareToDraw() = Unit
    }

    @Test fun twoShotsOverTheSameFileGetDifferentKeys() {
        val f = File("/tmp/newui/results/run1/output.png")
        val raw = Shot(Pic, ms = 1L, seed = 7L, file = f)
        val made = Shot(Pic, ms = 2L, seed = 7L, file = f)
        assertNotEquals(raw.key, made.key)
    }

    @Test fun aShotsKeyIsStableAcrossReads() {
        val shot = Shot(Pic, ms = 1L, seed = 7L, file = File("/tmp/a.png"))
        assertEquals(shot.key, shot.key)
    }

    @Test fun differentFilesStillGetDifferentKeys() {
        val a = Shot(Pic, ms = 1L, seed = 7L, file = File("/tmp/a.png"))
        val b = Shot(Pic, ms = 1L, seed = 7L, file = File("/tmp/b.png"))
        assertNotEquals(a.key, b.key)
    }
}
