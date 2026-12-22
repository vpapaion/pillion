package app.pillion.core

/** Timestamps use elapsed realtime, so changing the system clock never revives a stale fix. */
internal object FixPolicy {
    fun fresh(now: Long, time: Long) = time > 0 && now - time in 0L..30_000L

    fun accept(now: Long, time: Long, accuracy: Float, previous: Long?, previousAccuracy: Float?): Boolean {
        if (!fresh(now, time)) return false
        if (previous == null || !fresh(now, previous)) return true
        if (time <= previous) return false
        // Avoid jumps to coarse network fixes while a recent, accurate fix is available.
        return now - previous >= 8_000 || previousAccuracy == null ||
            accuracy <= maxOf(50f, previousAccuracy * 3f)
    }
}
