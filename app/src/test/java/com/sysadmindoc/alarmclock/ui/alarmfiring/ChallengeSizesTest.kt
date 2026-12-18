package com.sysadmindoc.alarmclock.ui.alarmfiring

import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.ui.alarmedit.MATH_CHALLENGE_TYPES
import com.sysadmindoc.alarmclock.ui.alarmedit.challengePickerKey
import com.sysadmindoc.alarmclock.ui.alarmedit.challengePickerTypes
import com.sysadmindoc.alarmclock.ui.alarmedit.pickedChallengeType
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.Challenge
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChallengeGenerator
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChallengeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #80: the memory grid, Simon Says and emoji memory challenges had fixed sizes,
 * and math came as three separate picker entries.
 */
class ChallengeSizesTest {

    private val alarm = Alarm(
        id = 1L,
        hour = 6,
        minute = 0,
        memoryGridSize = 4,
        memoryPatternLength = 6,
        simonSequenceLength = 9,
        emojiPairs = 10
    )

    @Test
    fun `the memory challenge uses the alarm's grid size and pattern length`() {
        val challenge = buildChallenge(ChallengeType.MEMORY_PATTERN, alarm, "") as Challenge.MemoryPatternChallenge

        assertEquals(4, challenge.gridSize)
        assertEquals(6, challenge.pattern.size)
        assertEquals("every tile in the pattern is a different one", 6, challenge.pattern.toSet().size)
        assertTrue(challenge.pattern.all { it in 0 until 16 })
    }

    @Test
    fun `Simon Says plays as many steps as the alarm asks for`() {
        val challenge = buildChallenge(ChallengeType.SIMON_SAYS, alarm, "") as Challenge.SimonSaysChallenge

        assertEquals(9, challenge.sequence.size)
        assertTrue(challenge.sequence.all { it in 0..3 })
    }

    @Test
    fun `emoji memory deals the alarm's number of pairs`() {
        val challenge = buildChallenge(ChallengeType.EMOJI_MEMORY, alarm, "") as Challenge.EmojiMemoryChallenge

        assertEquals(20, challenge.cards.size)
        assertEquals((0 until 10).toSet(), challenge.cards.toSet())
        assertTrue(challenge.cards.groupingBy { it }.eachCount().values.all { it == 2 })
    }

    @Test
    fun `an alarm left on the defaults gets the sizes these challenges always had`() {
        val plain = Alarm(id = 2L, hour = 6, minute = 0)

        val memory = buildChallenge(ChallengeType.MEMORY_PATTERN, plain, "") as Challenge.MemoryPatternChallenge
        assertEquals(3, memory.gridSize)
        assertEquals(4, memory.pattern.size)

        repeat(20) {
            val simon = buildChallenge(ChallengeType.SIMON_SAYS, plain, "") as Challenge.SimonSaysChallenge
            assertTrue(simon.sequence.size in 4..6)
        }

        val emoji = buildChallenge(ChallengeType.EMOJI_MEMORY, plain, "") as Challenge.EmojiMemoryChallenge
        assertEquals(16, emoji.cards.size)
        assertEquals(3_000L, emoji.revealDurationMs)
    }

    @Test
    fun `a pattern can't be longer than its grid has tiles`() {
        val challenge = ChallengeGenerator.memoryPattern(gridSize = 3, length = 40)

        assertEquals(9, challenge.pattern.size)
        assertEquals(9, challenge.pattern.toSet().size)
    }

    @Test
    fun `math is one picker entry and keeps its level when picked again`() {
        val pickerTypes = challengePickerTypes()

        assertEquals(1, pickerTypes.count { it in MATH_CHALLENGE_TYPES })
        assertFalse("MATH_EASY" in pickerTypes)
        assertFalse("MATH_HARD" in pickerTypes)
        MATH_CHALLENGE_TYPES.forEach { assertEquals("MATH_MEDIUM", it.challengePickerKey()) }

        assertEquals("MATH_HARD", pickedChallengeType(current = "MATH_HARD", pickerKey = "MATH_MEDIUM"))
        assertEquals("MATH_MEDIUM", pickedChallengeType(current = "SHAKE", pickerKey = "MATH_MEDIUM"))
        assertEquals("SHAKE", pickedChallengeType(current = "MATH_EASY", pickerKey = "SHAKE"))
    }

    @Test
    fun `every other challenge type still has its own picker entry`() {
        val pickerTypes = challengePickerTypes()

        ChallengeType.entries
            .map { it.name }
            .filter { it !in MATH_CHALLENGE_TYPES }
            .forEach { assertTrue("$it is missing from the picker", it in pickerTypes) }
    }
}
