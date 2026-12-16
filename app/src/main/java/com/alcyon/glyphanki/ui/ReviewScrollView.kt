package com.alcyon.glyphanki.ui

import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.Window
import android.widget.FrameLayout
import com.alcyon.glyphanki.input.VolumeKeys

/** Keep the same input target when switching between the card, keyboard and black screen. */
class ReviewRoot(context: Context, attrs: AttributeSet) : FrameLayout(context, attrs) {
    override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean =
        VolumeKeys.shared.handle(event) || super.dispatchKeyEventPreIme(event)
}

class ReviewScrollView(context: Context, attrs: AttributeSet) : android.widget.ScrollView(context, attrs) {
    override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean =
        VolumeKeys.shared.handle(event) || super.dispatchKeyEventPreIme(event)
}

/** Fallback for devices that deliver events directly to the window. */
private class ReviewKeyCallback(private val original: Window.Callback) : Window.Callback by original {
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        VolumeKeys.shared.handle(event) || original.dispatchKeyEvent(event)
}

internal fun Window.captureReviewKeys() {
    if (callback !is ReviewKeyCallback) callback = ReviewKeyCallback(callback)
}
