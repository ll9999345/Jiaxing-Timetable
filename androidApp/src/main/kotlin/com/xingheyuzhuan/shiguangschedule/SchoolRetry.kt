package com.xingheyuzhuan.shiguangschedule

/** One visit, one optional retry of the official account's collapsed menu.
 * All times use elapsedRealtime. No destinations or account data survive a visit. */
internal class SchoolRetry {
    private var id = -1
    private var first = 0L
    private var stableSince = -1L
    private var closed = false
    var pending = false
        private set

    fun sent(window: Int, now: Long) {
        if (id >= 0 || window < 0) { cancel(); return }
        id = window
        first = now
    }
    fun cancel() { closed = true; pending = false }
    fun permits(window: Int, collapsedAndFocused: Boolean) =
        !closed && id >= 0 && window == id && collapsedAndFocused

    fun observe(window: Int, collapsedAndFocused: Boolean, now: Long, deadline: Long): Boolean {
        if (!permits(window, collapsedAndFocused) || now < first || now >= deadline) {
            cancel()
            return false
        }
        if (pending || now - first < 950L) return false
        if (stableSince < 0L) stableSince = now
        if (now - stableSince < 120L || deadline - now < 250L) return false
        pending = true
        return true
    }
}
