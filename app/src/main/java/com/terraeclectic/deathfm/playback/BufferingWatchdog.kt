package com.terraeclectic.deathfm.playback

/**
 * Decides when a stream stuck buffering (connection open, no data) should be
 * restarted. Pure state: the caller reports what the player is doing with
 * [update], sets a timer for the returned deadline and calls [onDeadline] when
 * it fires. All times are milliseconds on one monotonic clock.
 *
 * Each restart in a row waits twice as long as the one before, up to
 * [maxDelayMs]; after [maxAttempts] it gives up. The count starts again once
 * audio plays, or once playback is no longer wanted.
 */
class BufferingWatchdog(
    private val timeoutMs: Long = 15_000,
    private val maxDelayMs: Long = 120_000,
    private val maxAttempts: Int = 5,
) {
    private var attempts = 0
    private var deadlineMs: Long? = null

    /**
     * [wanted]: the user wants to hear audio here. [failed]: the player stopped
     * on an error, which only counts as stalled after a restart made here.
     * Returns the current deadline, or null for no timer. Repeating a stalled
     * report doesn't move the deadline.
     */
    fun update(wanted: Boolean, playing: Boolean, buffering: Boolean, failed: Boolean, nowMs: Long): Long? {
        if (!wanted || playing) {
            attempts = 0
            deadlineMs = null
        } else if (!buffering && !(failed && attempts > 0)) {
            deadlineMs = null
        } else if (deadlineMs == null && attempts < maxAttempts) {
            deadlineMs = nowMs + (timeoutMs shl attempts).coerceAtMost(maxDelayMs)
        }
        return deadlineMs
    }

    /** True if the stream should be restarted now. */
    fun onDeadline(nowMs: Long): Boolean {
        val deadline = deadlineMs ?: return false
        if (nowMs < deadline) return false
        deadlineMs = null
        attempts++
        return true
    }
}
