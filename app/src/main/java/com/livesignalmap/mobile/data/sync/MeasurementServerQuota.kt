package com.livesignalmap.mobile.data.sync

internal class MeasurementServerQuota(
    private val read: () -> String? = { null },
    private val persist: (String) -> Unit = {}
) {
    data class Refund(val id: String, val attempt: Int, val previousDue: Long)

    private data class State(val deadline: Long, val refund: Refund? = null) {
        fun encode(): String = refund?.let { "$deadline,${it.id},${it.attempt},${it.previousDue}" }
            ?: deadline.toString()
    }

    private var state: State? = null
    private var dirty = false

    @Synchronized
    fun resumeAt(now: Long): Long? = restore().deadline.takeIf { it > now }

    @Synchronized
    fun record(header: String?, now: Long, refund: Refund) {
        val delay = retrySeconds(header) * 1_000
        val deadline = now.coerceAtMost(Long.MAX_VALUE - delay) + delay
        state = State(maxOf(restore().deadline, deadline), refund)
        dirty = true
        flush()
    }

    @Synchronized
    fun pendingRefund(): Refund? {
        val restored = restore()
        flush()
        return restored.refund
    }

    @Synchronized
    fun finishRefund() {
        state = State(restore().deadline)
        dirty = true
        flush()
    }

    private fun flush() {
        if (dirty) {
            persist(checkNotNull(state).encode())
            dirty = false
        }
    }

    private fun restore(): State {
        state?.let { return it }
        val parts = read()?.split(',')
        val restored = when (parts?.size) {
            null -> State(0)
            1 -> State(parts[0].toLong())
            4 -> State(parts[0].toLong(), Refund(parts[1], parts[2].toInt(), parts[3].toLong()))
            else -> error("Invalid stored measurement quota state")
        }
        state = restored
        return restored
    }

    private fun retrySeconds(header: String?): Long {
        val value = header?.trim()?.takeIf { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }
            ?: return FALLBACK_SECONDS
        val digits = value.trimStart('0')
        if (digits.isEmpty()) return FALLBACK_SECONDS
        return (digits.toLongOrNull() ?: MAX_SECONDS).coerceAtMost(MAX_SECONDS)
    }

    private companion object {
        const val FALLBACK_SECONDS = 300L
        const val MAX_SECONDS = 86_400L
    }
}
