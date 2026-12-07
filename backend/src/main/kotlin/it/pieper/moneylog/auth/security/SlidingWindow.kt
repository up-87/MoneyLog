package it.pieper.moneylog.auth.security

import java.time.Duration
import java.time.Instant
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * At most [limit] events per key within the last [duration], counted in memory. Keys nothing
 * happened to lately are forgotten now and then, so that many keys cannot fill the memory.
 */
internal class SlidingWindow(private val limit: Int, private val duration: Duration) {
    private val events = ConcurrentHashMap<String, ArrayDeque<Instant>>()
    private val calls = AtomicLong()

    fun full(key: String): Boolean = within(key) { it.size >= limit }

    /** Counts one more for [key] unless the limit is reached; whether it was counted. */
    fun record(key: String): Boolean = within(key) { if (it.size >= limit) false else it.add(Instant.now()) }

    fun clear(key: String) {
        events.remove(key)
    }

    fun reset() = events.clear()

    private fun <T> within(key: String, action: (ArrayDeque<Instant>) -> T): T {
        val now = Instant.now()
        if (calls.incrementAndGet() % CLEANUP_INTERVAL == 0L) cleanup(now)
        val timestamps = events.computeIfAbsent(key) { ArrayDeque() }
        return synchronized(timestamps) {
            expire(timestamps, now)
            action(timestamps)
        }
    }

    private fun cleanup(now: Instant) {
        events.entries.removeIf { (_, timestamps) ->
            synchronized(timestamps) {
                expire(timestamps, now)
                timestamps.isEmpty()
            }
        }
    }

    private fun expire(timestamps: ArrayDeque<Instant>, now: Instant) {
        val cutoff = now.minus(duration)
        while (timestamps.peekFirst()?.isBefore(cutoff) == true) timestamps.removeFirst()
    }

    private companion object {
        const val CLEANUP_INTERVAL = 1_024L
    }
}
