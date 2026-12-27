package com.terraeclectic.deathfm.playback

import com.terraeclectic.deathfm.playback.BufferingWatchdog.Action.GIVE_UP
import com.terraeclectic.deathfm.playback.BufferingWatchdog.Action.NONE
import com.terraeclectic.deathfm.playback.BufferingWatchdog.Action.RESTART
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BufferingWatchdogTest {
    private val watchdog = BufferingWatchdog(timeoutMs = 10, maxDelayMs = 40, maxAttempts = 4)

    private fun buffering(now: Long) = watchdog.update(wanted = true, playing = false, buffering = true, failed = false, nowMs = now)
    private fun playing(now: Long) = watchdog.update(wanted = true, playing = true, buffering = false, failed = false, nowMs = now)

    /** Lets the armed timer fire and returns how long it was. */
    private fun expire(from: Long): Long {
        val deadline = buffering(from)!!
        assertEquals(RESTART, watchdog.onDeadline(deadline))
        return deadline - from
    }

    @Test
    fun stuckForeverRestartsWithBackoffAndThenGivesUp() {
        var now = 0L
        val restartsAt = mutableListOf<Long>()
        val gaveUpAt = mutableListOf<Long>()
        // Every restart goes straight back to buffering and never produces audio.
        repeat(1_000) {
            now = buffering(now) ?: return@repeat
            when (watchdog.onDeadline(now)) {
                RESTART -> restartsAt += now
                GIVE_UP -> gaveUpAt += now
                NONE -> {}
            }
        }
        assertEquals(listOf(10L, 30L, 70L, 110L), restartsAt) // waits of 10, 20, 40, 40
        assertEquals(listOf(150L), gaveUpAt) // once, after the last restart had its 40
        assertNull(buffering(now + 1_000_000))
    }

    @Test
    fun repeatedReportsDoNotPostponeTheDeadline() {
        assertEquals(10L, buffering(0))
        assertEquals(10L, buffering(9))
        assertEquals(NONE, watchdog.onDeadline(9))
        assertEquals(RESTART, watchdog.onDeadline(10))
    }

    @Test
    fun audioResetsTheCount() {
        assertEquals(10L, expire(0))
        assertEquals(20L, expire(100))
        assertNull(playing(200))
        assertEquals(10L, expire(300))
    }

    @Test
    fun nothingHappensWhenPlaybackIsNotWanted() {
        buffering(0)
        assertNull(watchdog.update(wanted = false, playing = false, buffering = true, failed = false, nowMs = 5))
        assertEquals(NONE, watchdog.onDeadline(1_000))
    }

    @Test
    fun stoppingResetsTheCount() {
        repeat(4) { expire(it * 100L) }
        assertEquals(GIVE_UP, watchdog.onDeadline(buffering(900)!!))
        assertNull(buffering(1_000))
        watchdog.update(wanted = false, playing = false, buffering = false, failed = false, nowMs = 1_001)
        assertEquals(10L, expire(2_000))
    }

    @Test
    fun aBriefNonBufferingStateKeepsTheCount() {
        expire(0)
        assertNull(watchdog.update(wanted = true, playing = false, buffering = false, failed = false, nowMs = 11))
        assertEquals(20L, expire(20))
    }

    @Test
    fun aFailedReconnectIsRetriedButAnUnrelatedErrorIsNot() {
        fun failed(now: Long) = watchdog.update(wanted = true, playing = false, buffering = false, failed = true, nowMs = now)
        assertNull(failed(0))
        expire(0)
        assertEquals(30L, failed(10))
    }
}
