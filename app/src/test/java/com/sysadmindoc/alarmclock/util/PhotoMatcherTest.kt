package com.sysadmindoc.alarmclock.util

import java.util.Random
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Photo Match has to mean "stand at that spot". The color-histogram score it
 * replaced passed this test's rearranged room (same colors, moved around) at
 * about 0.99 and failed the same room at half brightness at about 0.2.
 *
 * The rooms are drawn straight at the 64x64 thumbnail size the matcher works
 * on: a window in a frame, a cabinet, a counter and a lower cabinet on a beige
 * wall, with sensor-like noise.
 */
class PhotoMatcherTest {

    private class Box(val x0: Int, val y0: Int, val x1: Int, val y1: Int, val rgb: IntArray)

    private val kitchen = listOf(
        Box(6, 6, 26, 26, FRAME), Box(8, 8, 24, 24, WINDOW),
        Box(40, 4, 60, 34, CABINET),
        Box(0, 44, 64, 52, COUNTER),
        Box(0, 52, 64, 64, CABINET)
    )

    // The same colors in about the same amounts, in other places.
    private val rearranged = listOf(
        Box(38, 36, 58, 56, FRAME), Box(40, 38, 56, 54, WINDOW),
        Box(4, 30, 24, 60, CABINET),
        Box(0, 12, 64, 20, COUNTER),
        Box(0, 0, 64, 12, CABINET)
    )

    private val reference = scene(kitchen, seed = 1)

    @Test
    fun `the same spot passes in other light and from a slightly different place`() {
        val sameSpot = mapOf(
            "another shot" to scene(kitchen, seed = 2),
            "half the light" to scene(kitchen, gain = doubleArrayOf(0.55, 0.55, 0.55), seed = 3),
            "a third of the light" to scene(kitchen, gain = doubleArrayOf(0.3, 0.3, 0.3), seed = 4, noise = 4.0),
            "a warm lamp" to scene(kitchen, gain = doubleArrayOf(0.85, 0.72, 0.52), seed = 5),
            "moved 3 and 2" to scene(kitchen, dx = 3, dy = 2, seed = 6),
            "moved 5 and 4" to scene(kitchen, dx = 5, dy = 4, seed = 7),
            "moved and dimmer" to scene(kitchen, dx = 3, dy = 2, gain = doubleArrayOf(0.6, 0.6, 0.6), seed = 8)
        )

        sameSpot.forEach { (name, capture) ->
            val score = PhotoMatcher.similarity(capture, reference)
            assertTrue("$name scored $score", score >= PhotoMatcher.MATCH_THRESHOLD)
        }
    }

    @Test
    fun `a different spot with the same colors fails`() {
        val elsewhere = scene(rearranged, seed = 9)

        // Color alone can't tell them apart; the layout does.
        assertTrue(PhotoMatcher.colorSimilarity(elsewhere, reference) > 0.9f)
        val score = PhotoMatcher.similarity(elsewhere, reference)
        assertTrue("rearranged room scored $score", score < PhotoMatcher.MATCH_THRESHOLD)
    }

    @Test
    fun `a bare wall in the kitchen's beige fails`() {
        val wall = scene(emptyList(), seed = 10)

        val score = PhotoMatcher.similarity(wall, reference)
        assertTrue("bare wall scored $score", score < PhotoMatcher.MATCH_THRESHOLD)
    }

    @Test
    fun `dimming leaves the layout alone`() {
        val dim = scene(kitchen, gain = doubleArrayOf(0.5, 0.5, 0.5), seed = 11)

        assertTrue(PhotoMatcher.layoutSimilarity(dim, reference) > 0.9f)
    }

    @Test
    fun `an identical picture scores 1 and a black one has a neutral color score`() {
        assertEquals(1f, PhotoMatcher.similarity(reference, reference), 0.0001f)
        val black = IntArray(reference.size) { 0xFF000000.toInt() or 0x030303 }
        assertEquals(0.5f, PhotoMatcher.colorSimilarity(black, reference), 0.0001f)
    }

    private fun scene(
        boxes: List<Box>,
        dx: Int = 0,
        dy: Int = 0,
        gain: DoubleArray = doubleArrayOf(1.0, 1.0, 1.0),
        seed: Long,
        noise: Double = 6.0
    ): IntArray {
        val random = Random(seed)
        return IntArray(SIDE * SIDE) { i ->
            val x = i % SIDE - dx
            val y = i / SIDE - dy
            val rgb = boxes.lastOrNull { x >= it.x0 && x < it.x1 && y >= it.y0 && y < it.y1 }?.rgb ?: WALL
            fun channel(c: Int) =
                (rgb[c] * gain[c] + random.nextDouble() * 2 * noise - noise).roundToInt().coerceIn(0, 255)
            (0xFF shl 24) or (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
        }
    }

    private companion object {
        const val SIDE = 64
        val WALL = intArrayOf(222, 204, 172)
        val WINDOW = intArrayOf(170, 205, 235)
        val CABINET = intArrayOf(120, 78, 46)
        val COUNTER = intArrayOf(70, 70, 74)
        val FRAME = intArrayOf(245, 245, 240)
    }
}
