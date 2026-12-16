package com.alcyon.glyphanki

import com.alcyon.glyphanki.anki.AnkiCard
import com.alcyon.glyphanki.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewEngineTest {
    private val card = AnkiCard(55, 1, "Q", "A", null, null)

    @Test fun rapidInputCannotGradeTwiceAndTheSameCardCanReturn() = runTest {
        val queue = ArrayDeque(listOf(card, card))
        val grades = mutableListOf<Int>()
        val sides = mutableListOf<Boolean>()
        val engine = ReviewEngine(
            next = { queue.removeFirstOrNull() },
            answer = { _, ease, _ -> grades.add(ease); delay(300); true },
            display = { _, back -> sides.add(back) }, saving = {}, now = { currentTime }
        )
        val result = async { engine.run() }
        runCurrent()
        assertTrue(engine.press(Input.UP))
        assertFalse(engine.press(Input.UP))
        runCurrent()
        assertFalse(engine.press(Input.REVEAL))
        // A distinct press works as soon as the answer is visible.
        assertTrue(engine.press(Input.DOWN))
        assertFalse(engine.press(Input.DOWN))
        runCurrent()
        assertFalse(engine.press(Input.UP))
        advanceUntilIdle()
        assertTrue(engine.press(Input.REVEAL))
        advanceUntilIdle()
        assertTrue(engine.press(Input.GOOD))
        assertTrue(result.await())
        assertEquals(listOf(1, 3), grades)
        assertEquals(listOf(false, true, false, true), sides)
    }

    @Test fun inputIsArmedBeforePublishingAndCannotSpillIntoTheNextSide() = runTest {
        val queue = ArrayDeque(listOf(card))
        val grades = mutableListOf<Int>()
        lateinit var engine: ReviewEngine
        engine = ReviewEngine(
            next = { queue.removeFirstOrNull() },
            answer = { _, ease, _ -> grades.add(ease); true },
            display = { _, _ ->
                assertFalse(engine.press(Input.DOWN))
                delay(120)
                assertFalse(engine.press(Input.UP))
            },
            saving = { assertFalse(engine.press(Input.AGAIN)) },
            now = { currentTime },
            ready = { back ->
                assertFalse(engine.press(if (back) Input.REVEAL else Input.GOOD))
                assertTrue(engine.press(Input.UP))
                assertFalse(engine.press(Input.DOWN))
            }
        )
        assertTrue(engine.run())
        assertEquals(listOf(3), grades)
        assertFalse(engine.press(Input.DOWN))
    }

    @Test fun unconfirmedGradeStopsWithoutRetryOrSkip() = runTest {
        var loads = 0
        var writes = 0
        val engine = ReviewEngine(
            next = { loads++; card },
            answer = { _, _, _ -> writes++; false },
            display = { _, _ -> }, saving = {}, now = { currentTime }
        )
        val result = async { runCatching { engine.run() } }
        runCurrent()
        engine.press(Input.DOWN)
        advanceUntilIdle()
        engine.press(Input.AGAIN)
        assertTrue(result.await().exceptionOrNull() is GradeUnconfirmed)
        assertEquals(1, writes)
        assertEquals(1, loads)
    }

    @Test fun emptyQueueNeverShowsOrGradesACard() = runTest {
        val engine = ReviewEngine({ null }, { _, _, _ -> error("write") },
            { _, _ -> error("display") }, {}, { 0L })
        assertFalse(engine.run())
    }

    @Test fun stopWhileShowingBackCannotSaveAnAnswer() = runTest {
        val engine = ReviewEngine({ card }, { _, _, _ -> error("write") }, { _, _ -> }, {}, { 0L })
        val session = launch { engine.run() }
        runCurrent()
        engine.press(Input.UP)
        advanceUntilIdle()
        session.cancelAndJoin()
        assertFalse(engine.press(Input.GOOD))
    }
}
