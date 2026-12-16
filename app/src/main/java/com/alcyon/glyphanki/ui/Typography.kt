package com.alcyon.glyphanki.ui

import android.graphics.Typeface
import android.text.SpannableString
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.core.view.children

/** Keep the same face on inflated screens, dynamically added rows and the deck picker. */
internal fun View.applyTypography(title: TextView? = null) {
    val body = Typeface.createFromAsset(context.assets, "fonts/UDDigiKyokashoN-R.ttf")
    fun apply(view: View) {
        when (view) {
            is ViewGroup -> view.children.forEach(::apply)
            is TextView -> if (view === title) {
                view.typeface = Typeface.createFromAsset(context.assets, "fonts/Ndot-57.otf")
            } else {
                view.setTypeface(body, view.typeface?.style ?: Typeface.NORMAL)
            }
        }
    }
    apply(this)
}

internal fun EditText.styleFieldHint() {
    hint = SpannableString(hint).apply {
        setSpan(StyleSpan(Typeface.ITALIC), 0, length, 0)
        setSpan(RelativeSizeSpan(0.9f), 0, length, 0)
    }
}
