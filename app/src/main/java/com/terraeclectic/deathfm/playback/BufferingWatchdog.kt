package com.terraeclectic.deathfm.playback

/**
 * Decides when a stream stuck buffering (connection open, no data) should be
 * restarted. Pure state: the caller reports what the player is doing with
 * [update], sets a timer for the returned deadline and calls [onDeadline] when
 * it fires. All times are milliseconds on one monotonic clock.
 *
 * Each restart in a row waits twice as long as the one before, up to
 * [maxDelayMs]; if the last of [maxAttempts] restarts also stays silent that
 * long, it gives up. The count starts again once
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
        } else if (deadlineMs == null && attempts <= maxAttempts) {
            deadlineMs = nowMs + (timeoutMs shl attempts).coerceAtMost(maxDelayMs)
        }
        return deadlineMs
    }

    enum class Action { NONE, RESTART, GIVE_UP }

    /** What to do now that the timer fired. After [Action.GIVE_UP] nothing more happens until playback is asked for again. */
    fun onDeadline(nowMs: Long): Action {
        val deadline = deadlineMs ?: return Action.NONE
        if (nowMs < deadline) return Action.NONE
        deadlineMs = null
        attempts++
        return if (attempts > maxAttempts) Action.GIVE_UP else Action.RESTART
    }
}
