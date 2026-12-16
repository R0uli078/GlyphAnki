package com.alcyon.glyphanki.ui

/** Main-thread counters for Test keys. No history, card data, key values or persistent storage. */
internal class BlackScreenStats {
    var presses = 0
        private set
    var interruptions = 0
        private set
    var leftForeground = false
        private set

    fun received() { presses++ }
    fun lostFocus() { interruptions++ }
    fun leftApp() { leftForeground = true }

    companion object {
        var last: BlackScreenStats? = null
            private set

        fun start() = BlackScreenStats().also { last = it }
    }
}
