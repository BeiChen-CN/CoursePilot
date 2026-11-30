package app.coursepilot.android.data.attendance

/** Pure polling curve so the service and tests share one policy. */
data class AttendancePollPolicy(
    val activeIntervalMs: Long = 20_000,
    val idleIntervalMs: Long = 60_000,
    val jitterMs: Long = 5_000,
    val idleJitterMs: Long = 10_000,
    val baseBackoffMs: Long = 30_000,
    val maxBackoffMs: Long = 10 * 60_000,
    val activeWindowMs: Long = 10 * 60_000,
) {
    /** [random] is in 0..1; production passes a secure random double. */
    fun interval(active: Boolean, random: Double): Long {
        val base = if (active) activeIntervalMs else idleIntervalMs
        val jitter = if (active) jitterMs else idleJitterMs
        return base + (jitter * random.coerceIn(0.0, 1.0)).toLong()
    }

    fun backoff(failures: Int, random: Double): Long {
        val exponent = (failures - 1).coerceIn(0, 10)
        val base = baseBackoffMs shl exponent
        val capped = base.coerceAtMost(maxBackoffMs)
        val jitter = (capped / 4.0 * random.coerceIn(0.0, 1.0)).toLong()
        return (capped + jitter).coerceAtMost(maxBackoffMs)
    }

    fun isActive(lastEventAt: Long?, now: Long): Boolean =
        lastEventAt != null && now - lastEventAt <= activeWindowMs
}
