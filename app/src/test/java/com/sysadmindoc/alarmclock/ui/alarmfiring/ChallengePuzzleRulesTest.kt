package com.sysadmindoc.alarmclock.ui.alarmfiring

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.CHESS_DARK_SQUARE
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.CHESS_LIGHT_SQUARE
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.CHESS_MATE_PUZZLES
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.Challenge
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChallengeGenerator
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChallengeType
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.SPOT_DIFFERENCE_COLORS
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.contrastRatio
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A puzzle has to be solvable, and only one of its answers may be right. */
class ChallengePuzzleRulesTest {

    @Test
    fun `every chess puzzle has one mating choice and three legal moves that don't mate`() {
        CHESS_MATE_PUZZLES.forEach { puzzle ->
            val start = ChessPosition(puzzle.board)
            val name = puzzle.answer
            assertEquals(name, 64, puzzle.board.size)
            assertEquals(name, 1, puzzle.board.count { it == "K" })
            assertEquals(name, 1, puzzle.board.count { it == "k" })
            assertFalse("$name starts with a king already in check", start.inCheck(true) || start.inCheck(false))
            assertEquals(name, 4, puzzle.choices.toSet().size)

            puzzle.choices.forEach { choice ->
                val after = start.play(choice)
                val mates = after.inCheck(white = false) && after.moves(white = false).isEmpty()
                assertEquals("$choice in the puzzle solved by $name", choice == puzzle.answer, mates)
            }
        }
    }

    @Test
    fun `chess squares stand apart and both sides' letters read on them`() {
        assertTrue(contrastRatio(CHESS_LIGHT_SQUARE, CHESS_DARK_SQUARE) >= 1.5f)
        listOf(TextPrimary, AccentRed).forEach { piece ->
            assertTrue(contrastRatio(piece, CHESS_LIGHT_SQUARE) >= 4.5f)
            assertTrue(contrastRatio(piece, CHESS_DARK_SQUARE) >= 4.5f)
        }
    }

    @Test
    fun `the changed tile always changes to a color that looks different`() {
        repeat(1_000) {
            val puzzle = ChallengeGenerator.generate(ChallengeType.SPOT_DIFFERENCE)
                as Challenge.SpotDifferenceChallenge
            val before = puzzle.baseTiles[puzzle.changedIndex]
            assertNotEquals(before, puzzle.changedTile)
            val distance = distance(SPOT_DIFFERENCE_COLORS[before], SPOT_DIFFERENCE_COLORS[puzzle.changedTile])
            assertTrue("colors $before and ${puzzle.changedTile} are only $distance apart", distance >= 35f)
        }
    }

    /** CIE76: about 2 is the smallest difference people notice side by side. */
    private fun distance(a: Color, b: Color): Float {
        val (l1, a1, b1) = a.convert(ColorSpaces.CieLab)
        val (l2, a2, b2) = b.convert(ColorSpaces.CieLab)
        return sqrt((l1 - l2) * (l1 - l2) + (a1 - a2) * (a1 - a2) + (b1 - b2) * (b1 - b2))
    }
}

/** Enough chess to referee a mate in one: no castling, en passant or promotion. */
private class ChessPosition(private val squares: List<String>) {

    /** Plays a move written like "Qxf8" or "Kc7", failing unless it's legal. */
    fun play(choice: String): ChessPosition {
        val target = (choice.last().digitToInt().let { 8 - it }) * 8 + (choice[choice.length - 2] - 'a')
        assertEquals("$choice and what it takes", 'x' in choice, squares[target] != ".")
        val move = moves(white = true).filter { (from, to) -> to == target && squares[from] == choice.take(1) }
        assertEquals("legal ways to play $choice", 1, move.size)
        return after(move.single())
    }

    fun moves(white: Boolean): List<Pair<Int, Int>> =
        reach(white).filterNot { after(it).inCheck(white) }

    fun inCheck(white: Boolean): Boolean {
        val king = squares.indexOf(if (white) "K" else "k")
        return reach(!white).any { it.second == king }
    }

    private fun after(move: Pair<Int, Int>) = ChessPosition(
        squares.toMutableList().also {
            it[move.second] = it[move.first]
            it[move.first] = "."
        }
    )

    private fun reach(white: Boolean): List<Pair<Int, Int>> = squares.indices
        .filter { squares[it] != "." && squares[it][0].isUpperCase() == white }
        .flatMap { from -> targets(from, white).map { from to it } }

    private fun targets(from: Int, white: Boolean): List<Int> {
        val straight = listOf(0 to 1, 0 to -1, 1 to 0, -1 to 0)
        val diagonal = listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1)
        return when (squares[from].lowercase()) {
            "p" -> pawnTargets(from, white)
            "n" -> listOf(1 to 2, 2 to 1, -1 to 2, -2 to 1, 1 to -2, 2 to -1, -1 to -2, -2 to -1)
                .flatMap { slide(from, it, white, steps = 1) }
            "k" -> (straight + diagonal).flatMap { slide(from, it, white, steps = 1) }
            "r" -> straight.flatMap { slide(from, it, white) }
            "b" -> diagonal.flatMap { slide(from, it, white) }
            else -> (straight + diagonal).flatMap { slide(from, it, white) }
        }
    }

    private fun pawnTargets(from: Int, white: Boolean): List<Int> {
        val forward = if (white) -1 else 1
        val ahead = generateSequence(at(from, forward, 0)) { at(it, forward, 0) }
            .take(if (from / 8 == (if (white) 6 else 1)) 2 else 1)
            .takeWhile { squares[it] == "." }
        val takes = listOfNotNull(at(from, forward, -1), at(from, forward, 1))
            .filter { squares[it] != "." && squares[it][0].isUpperCase() != white }
        return ahead.toList() + takes
    }

    private fun slide(from: Int, step: Pair<Int, Int>, white: Boolean, steps: Int = 7): List<Int> = buildList {
        var here = from
        repeat(steps) {
            here = at(here, step.first, step.second) ?: return@buildList
            if (squares[here] != ".") {
                if (squares[here][0].isUpperCase() != white) add(here)
                return@buildList
            }
            add(here)
        }
    }

    private fun at(from: Int, down: Int, right: Int): Int? {
        val row = from / 8 + down
        val column = from % 8 + right
        return if (row in 0..7 && column in 0..7) row * 8 + column else null
    }
}
