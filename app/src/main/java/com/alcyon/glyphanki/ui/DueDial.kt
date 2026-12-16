package com.alcyon.glyphanki.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.widget.FrameLayout
import androidx.core.graphics.withTranslation
import com.alcyon.glyphanki.R
import com.alcyon.glyphanki.anki.DueCounts
import kotlin.math.roundToInt

/** A segmented gauge for the selected deck. The adjacent numbers are the exact counts. */
class DueDial(context: Context, attrs: AttributeSet) : FrameLayout(context, attrs) {
    private val colors = intArrayOf(context.getColor(R.color.due_new), context.getColor(R.color.due_learn),
        context.getColor(R.color.due_review))
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val ticks = IntArray(60)
    private val muted = context.getColor(R.color.card_border)

    init { setWillNotDraw(false) }

    fun show(counts: DueCounts) {
        ticks.fill(muted)
        if (counts.total > 0) {
            var start = 0
            var sum = 0L
            val values = listOf(counts.new, counts.learning, counts.review)
            val groups = values.count { it > 0 }
            values.forEachIndexed { index, count ->
                if (count > 0) {
                    sum += count
                    val end = (sum.toDouble() / counts.total * ticks.size).roundToInt()
                    if (end > start) {
                        val gap = if (groups > 1 && end - start > 1) 1 else 0
                        ticks.fill(colors[index], start, end - gap)
                    }
                    start = end
                }
            }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val radius = minOf(width, height) * 0.465f
        ink.strokeWidth = radius * 0.058f
        canvas.withTranslation(width / 2f, height / 2f) {
            for (color in ticks) {
                ink.color = color
                drawLine(0f, -radius, 0f, -radius * .865f, ink)
                rotate(6f)
            }
        }
    }
}
