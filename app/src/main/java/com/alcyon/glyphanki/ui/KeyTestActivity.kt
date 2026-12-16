package com.alcyon.glyphanki.ui

import android.content.res.ColorStateList
import android.os.Bundle
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.alcyon.glyphanki.R
import com.alcyon.glyphanki.anki.AnkiCard
import com.alcyon.glyphanki.databinding.ActivityKeyTestBinding
import com.alcyon.glyphanki.input.VolumeKeys
import com.alcyon.glyphanki.prefs.HIDE_OVERLAYS
import com.alcyon.glyphanki.session.Input
import com.alcyon.glyphanki.session.ReviewEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class PracticeState(
    val up: Int = 0, val down: Int = 0, val index: Int = 0,
    val back: Boolean = false, val example: String = "",
    val key: Input? = null, val action: Int = 0
)

/** Session-local only. Rotation preserves the counts and the current sample side. */
internal class KeyPractice : ViewModel() {
    val state = MutableStateFlow(PracticeState())
    private val samples = listOf(
        AnkiCard(1, 0, "2 + 2", "4", null, null),
        AnkiCard(2, 0, "3 + 3", "6", null, null)
    )
    private lateinit var practice: ReviewEngine
    private var run: Job? = null

    init { reset() }

    fun reset() {
        run?.cancel()
        state.value = PracticeState()
        var index = 0
        practice = ReviewEngine(
            next = { samples[index] },
            answer = { _, _, _ ->
                index = (index + 1) % samples.size
                true
            },
            display = { card, back ->
                state.update { it.copy(index = index, back = back,
                    example = if (back) card.backHtml else card.frontHtml) }
            },
            saving = {},
            now = android.os.SystemClock::elapsedRealtime
        )
        run = viewModelScope.launch { practice.run() }
    }

    fun press(key: Input) {
        val action = when {
            !state.value.back -> R.string.reveal
            key == Input.UP -> R.string.good
            else -> R.string.again
        }
        // Count actual hardware events even if the sample is still changing sides.
        val accepted = practice.press(key)
        state.update { it.copy(
            up = it.up + if (key == Input.UP) 1 else 0,
            down = it.down + if (key == Input.DOWN) 1 else 0,
            key = if (accepted) key else it.key,
            action = if (accepted) action else it.action
        ) }
    }
}

class KeyTestActivity : ComponentActivity() {
    private lateinit var ui: ActivityKeyTestBinding
    private val practice: KeyPractice by viewModels()
    private var timeout: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = ActivityKeyTestBinding.inflate(layoutInflater)
        setContentView(ui.root)
        applyInsets()
        ui.root.applyTypography(ui.title)
        ui.upCount.typeface = ui.title.typeface
        ui.downCount.typeface = ui.title.typeface
        BlackScreenStats.last?.let { last ->
            ui.lastBlack.isVisible = true
            val background = if (last.leftForeground) getString(R.string.black_background) else ""
            ui.lastBlack.text = getString(R.string.last_black, last.presses, last.interruptions, background)
        }
        ui.done.setOnClickListener { finish() }
        ui.resetTest.setOnClickListener {
            practice.reset()
            waitForKey()
        }
        lifecycleScope.launch { practice.state.collect(::render) }
    }

    private fun counter(label: TextView, number: TextView, count: Int) {
        val color = getColor(if (count > 0) R.color.due_review else R.color.caption_gray)
        number.text = getString(R.string.numeric_value, count)
        number.setTextColor(color)
        label.compoundDrawableTintList = ColorStateList.valueOf(color)
    }

    private fun render(state: PracticeState) = with(ui) {
        counter(upLabel, upCount, state.up)
        counter(downLabel, downCount, state.down)
        number.text = getString(R.string.test_card, state.index + 1)
        example.text = state.example
        help.setText(if (state.back) R.string.back_help else R.string.front_help)
        lastAction.isVisible = state.key != null
        state.key?.let {
            val name = getString(if (it == Input.UP) R.string.key_up else R.string.key_down)
            lastAction.text = getString(R.string.test_result, name, getString(state.action))
        }
        val both = state.up > 0 && state.down > 0
        result.setText(when {
            both -> R.string.both_detected
            state.up + state.down > 0 -> R.string.try_other
            else -> R.string.test_waiting
        })
        result.setTextColor(getColor(if (both) R.color.success_green else R.color.caption_gray))
    }

    private fun waitForKey() {
        timeout?.cancel()
        if (practice.state.value.key != null) return
        render(practice.state.value)
        timeout = lifecycleScope.launch {
            delay(5000)
            ui.result.setText(R.string.test_missing)
        }
    }

    override fun onResume() {
        super.onResume()
        window.captureReviewKeys()
        window.hideAppOverlays(getSharedPreferences("display_prefs", MODE_PRIVATE).getBoolean(HIDE_OVERLAYS, true))
        waitForKey()
        VolumeKeys.shared.testListener = { key ->
            timeout?.cancel()
            practice.press(key)
        }
    }

    override fun onPause() {
        VolumeKeys.shared.testListener = null
        timeout?.cancel()
        window.hideAppOverlays(false)
        super.onPause()
    }
}
