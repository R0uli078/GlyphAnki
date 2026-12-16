package com.alcyon.glyphanki.session

import com.alcyon.glyphanki.anki.AnkiCard
import kotlinx.coroutines.CompletableDeferred

enum class Input { UP, DOWN, REVEAL, GOOD, AGAIN }

class GradeUnconfirmed : Exception()

/** Main-thread review loop. Each visible side accepts exactly one action. */
class ReviewEngine(
    private val next: suspend () -> AnkiCard?,
    private val answer: suspend (AnkiCard, Int, Long) -> Boolean,
    private val display: suspend (AnkiCard, Boolean) -> Unit,
    private val saving: () -> Unit,
    private val now: () -> Long,
    private val ready: (Boolean) -> Unit = {},
    private val confirmed: (Int) -> Unit = {}
) {
    private var waiting: CompletableDeferred<Input>? = null
    private var showingBack = false

    fun press(key: Input): Boolean {
        val target = waiting ?: return false
        if (showingBack && key == Input.REVEAL) return false
        if (!showingBack && (key == Input.GOOD || key == Input.AGAIN)) return false
        return target.complete(key)
    }

    private suspend fun awaitPress(back: Boolean): Input {
        val target = CompletableDeferred<Input>()
        showingBack = back
        waiting = target
        try {
            // Publish the side only after the input handler is armed, even for synchronous taps.
            ready(back)
            return target.await()
        } finally {
            waiting = null
        }
    }

    suspend fun run(): Boolean {
        var reviewed = false
        while (true) {
            val card = next() ?: return reviewed
            display(card, false)
            val start = now()
            awaitPress(false)
            display(card, true)
            val key = awaitPress(true)
            val ease = if (key == Input.UP || key == Input.GOOD) 3 else 1
            saving()
            if (!answer(card, ease, now() - start)) throw GradeUnconfirmed()
            confirmed(ease)
            reviewed = true
        }
    }
}
