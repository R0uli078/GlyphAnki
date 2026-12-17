package com.alcyon.glyphanki.session

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class Phase { IDLE, LOADING, CONNECTING, CUSTOM, FRONT, BACK, SAVING, FINISHED }

data class ReviewCounts(val good: Int = 0, val again: Int = 0) {
    val total get() = good + again

    fun confirmed(ease: Int) = when (ease) {
        1 -> copy(again = again + 1)
        3 -> copy(good = good + 1)
        else -> error("Unsupported review grade")
    }
}

data class ReviewStatus(
    val phase: Phase = Phase.IDLE,
    val message: String = "",
    val phoneOnly: Boolean = false,
    val card: String = "",
    val counts: ReviewCounts = ReviewCounts(),
    val canReplay: Boolean = false,
    val audioFailed: Boolean = false,
    val stopping: Boolean = false
) {
    val showingText get() = phase == Phase.CONNECTING || phase == Phase.CUSTOM
    val running get() = phase != Phase.IDLE
    val capturesVolume get() = !stopping && (reviewing || phase == Phase.SAVING || phase == Phase.LOADING)
    val reviewing get() = phase == Phase.FRONT || phase == Phase.BACK
}

object ReviewSessionState {
    private val mutable = MutableStateFlow(ReviewStatus())
    val status = mutable.asStateFlow()
    fun update(value: ReviewStatus) { mutable.value = value }
}
