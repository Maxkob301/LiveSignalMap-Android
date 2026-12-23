package com.livesignalmap.mobile.data.location

import com.livesignalmap.mobile.domain.model.CampusLocationCheck
import com.livesignalmap.mobile.domain.model.CampusLocationStatus
import com.livesignalmap.mobile.domain.model.LocalOnlyReason
import com.livesignalmap.mobile.domain.service.CampusLocationChecker
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal data class CampusLocationSource(
    val provider: String,
    val collect: suspend ((CampusLocationUpdate) -> Unit) -> Unit
)

internal sealed interface CampusLocationUpdate {
    data class Fix(val fix: CampusFix) : CampusLocationUpdate
    data class Failure(val reason: LocalOnlyReason) : CampusLocationUpdate
}

internal class ForegroundCampusLocationChecker(
    private val unavailableReason: () -> LocalOnlyReason?,
    private val sources: () -> List<CampusLocationSource>,
    private val elapsedMillis: () -> Long,
    private val timeoutMillis: Long = 10_000L,
    private val diagnostics: CampusLocationDiagnostics? = null
) : CampusLocationChecker {
    override suspend fun check(): CampusLocationCheck {
        val startedAt = elapsedMillis()
        val result = checkSources(startedAt)
        diagnostics?.finished(elapsedMillis() - startedAt, result)
        return result
    }

    private suspend fun checkSources(startedAt: Long): CampusLocationCheck {
        unavailableReason()?.let { return CampusLocationCheck.unknown(it) }
        val available = sources()
        if (available.isEmpty()) return CampusLocationCheck.unknown(LocalOnlyReason.LOCATION_PROVIDER_UNAVAILABLE)
        val collection = Collection(available, startedAt)
        coroutineScope {
            val requests = available.map { source ->
                launch {
                    source.collect { collection.report(source.provider, it) }
                    collection.report(source.provider, null)
                }
            }
            try {
                while (true) {
                    val remaining = collection.remainingMillis() ?: break
                    withTimeoutOrNull(remaining) { collection.changed.receive() }
                }
            } finally {
                collection.close()
                requests.forEach { it.cancel() }
            }
        }
        unavailableReason()?.let { return CampusLocationCheck.unknown(it) }
        return collection.result()
    }

    private inner class Collection(sources: List<CampusLocationSource>, private val startedAt: Long) {
        private val deadline = startedAt + timeoutMillis
        private val pending = sources.mapTo(mutableSetOf()) { it.provider }
        private val assessment = Assessment()
        private var graceDeadline: Long? = null
        private var graceElapsed = false
        private var closed = false
        private var timedOut = false
        val changed = Channel<Unit>(Channel.CONFLATED)

        fun report(provider: String, update: CampusLocationUpdate?) {
            synchronized(this) { record(provider, update) }
            // Only wake the waiter. The callback has already committed the observation.
            changed.trySend(Unit)
        }

        private fun record(provider: String, update: CampusLocationUpdate?) {
            val now = elapsedMillis()
            if (closed || closeAtDeadline(now)) return

            when (update) {
                is CampusLocationUpdate.Fix -> {
                    val fix = update.fix
                    val check = StromynkaCampusZone.evaluate(fix, now)
                    assessment.record(provider, fix, check, now)
                    if (graceDeadline == null && check.status != CampusLocationStatus.UNKNOWN) {
                        graceDeadline = minOf(now + GRACE_MILLIS, deadline)
                    }
                    diagnostics?.candidate(provider, now - startedAt, now - fix.elapsedMillis, fix, check)
                }
                is CampusLocationUpdate.Failure -> {
                    assessment.failures.add(update.reason)
                    diagnostics?.failure(provider, now - startedAt, update.reason)
                }
                null -> pending.remove(provider)
            }
        }

        @Synchronized
        fun remainingMillis(): Long? {
            val now = elapsedMillis()
            if (closed || closeAtDeadline(now) || assessment.conflict || pending.all { assessment.isCurrent(it, now) }) {
                closed = true
                return null
            }
            return (if (graceElapsed) deadline else graceDeadline ?: deadline) - now
        }

        private fun closeAtDeadline(now: Long): Boolean {
            if (now >= deadline) {
                timedOut = true
                closed = true
            } else if (!graceElapsed && graceDeadline?.let { now >= it } == true) {
                graceElapsed = true
                closed = assessment.hasCurrent(now)
            }
            return closed
        }

        @Synchronized
        fun close() {
            closed = true
        }

        @Synchronized
        fun result() = assessment.result(elapsedMillis(), timedOut)
    }

    private data class Candidate(val fix: CampusFix, val check: CampusLocationCheck)

    private class Assessment {
        private val accepted = mutableMapOf<String, Candidate>()
        val failures = mutableSetOf<LocalOnlyReason>()
        var conflict = false
            private set

        fun record(provider: String, fix: CampusFix, check: CampusLocationCheck, now: Long) {
            if (check.status == CampusLocationStatus.UNKNOWN) {
                check.reason?.let(failures::add)
                return
            }
            conflict = conflict || accepted.any { (other, candidate) ->
                other != provider && candidate.check.status != check.status && isCurrent(other, now)
            }
            val current = accepted[provider]
            val candidate = Candidate(fix, check)
            if (current == null || candidateOrder.compare(candidate, current) > 0) {
                accepted[provider] = candidate
            }
        }

        fun isCurrent(provider: String, now: Long): Boolean =
            accepted[provider]?.let { it.check.at(now).status != CampusLocationStatus.UNKNOWN } == true

        fun hasCurrent(now: Long): Boolean = accepted.keys.any { isCurrent(it, now) }

        fun result(now: Long, timedOut: Boolean): CampusLocationCheck {
            if (conflict) return CampusLocationCheck.unknown(LocalOnlyReason.LOCATION_CONFLICT)
            accepted.values.filter { it.check.at(now).status != CampusLocationStatus.UNKNOWN }
                .maxWithOrNull(candidateOrder)?.let { return it.check }
            if (accepted.isNotEmpty()) failures.add(LocalOnlyReason.LOCATION_STALE)
            val reason = listOf(
                LocalOnlyReason.LOCATION_NEAR_BOUNDARY,
                LocalOnlyReason.LOCATION_ACCURACY,
                LocalOnlyReason.LOCATION_STALE,
                LocalOnlyReason.LOCATION_NO_COORDINATES
            ).firstOrNull { it in failures }
                ?: if (timedOut) LocalOnlyReason.LOCATION_TIMEOUT else LocalOnlyReason.LOCATION_PROVIDER_UNAVAILABLE
            return CampusLocationCheck.unknown(reason)
        }
    }

    private companion object {
        const val GRACE_MILLIS = 2_000L
        val candidateOrder = compareBy<Candidate> { it.fix.elapsedMillis }.thenBy { -it.fix.accuracyMeters }
    }
}
