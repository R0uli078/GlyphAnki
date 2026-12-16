package com.alcyon.glyphanki.ui

import android.content.Context
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View

/** Wait for the second tap before revealing buttons, so it cannot land on a grade. */
class BlackScreen(context: Context, attrs: AttributeSet) : View(context, attrs) {
    private var gestureStarted = -1L
    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            gestureStarted = e.downTime
            return true
        }

        override fun onSingleTapConfirmed(e: MotionEvent) = reveal(e)
        override fun onDoubleTapEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_UP) reveal(e)
            return true
        }
    })

    private fun reveal(event: MotionEvent): Boolean {
        if (isShown && gestureStarted == event.downTime) performClick()
        return true
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        gestureStarted = -1L
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        gestures.onTouchEvent(event)
        return true
    }

    override fun performClick() = super.performClick()
}
