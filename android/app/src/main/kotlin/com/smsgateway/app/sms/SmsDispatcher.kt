package com.smsgateway.app.sms

import com.smsgateway.app.data.MessageRepository
import com.smsgateway.app.data.SendLane
import com.smsgateway.app.util.logSupervisedFailure
import com.smsgateway.app.util.superviseForever
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Drains the persistent queue with one loop per [SendLane] (one per active SIM, plus one for messages
 * no active SIM takes). Each loop waits until its earliest QUEUED message is due, respects that SIM's
 * [RateLimiter] window, claims the message atomically and passes it to [SmsSender]. A SIM waiting
 * on its rate limit therefore never holds up another SIM. Runs until cancelled.
 *
 * Nothing here may stop sending while messages are queued: each lane and the expiry loop restart on
 * their own after an unexpected exception ([superviseForever]), a failed SIM lookup keeps the last
 * known SIMs, and every lane re-checks the queue every [recheckMs] in case a change was missed.
 */
class SmsDispatcher(
    private val repository: MessageRepository,
    private val sender: SmsSender,
    private val rateLimiter: RateLimiter,
    /** Active SIMs as (subscriptionId, slot). */
    private val activeSims: () -> List<Pair<Int, Int>>,
    private val defaultSubscriptionId: () -> Int?,
    private val clock: () -> Long = System::currentTimeMillis,
    private val laneRefreshMs: Long = LANE_REFRESH_MS,
    private val expireEveryMs: Long = EXPIRE_EVERY_MS,
    private val recheckMs: Long = RECHECK_MS,
    private val onFailure: (name: String, error: Throwable?) -> Unit = ::logSupervisedFailure,
) {
    suspend fun run() = coroutineScope {
        // Sending never waits for platform results; this only settles messages whose result is late.
        launch {
            supervised("expire") {
                while (true) {
                    repository.expireSending()
                    delay(expireEveryMs)
                }
            }
        }
        // A SIM change (inserted, removed, new default) restarts the lanes; collectLatest cancels the
        // old loops, which is safe: a claimed message is always handed over (see drain).
        lanes().distinctUntilChanged().collectLatest { lanes ->
            coroutineScope { lanes.forEach { lane -> launch { supervised("lane $lane") { runLane(lane) } } } }
        }
    }

    private fun lanes(): Flow<List<SendLane>> = flow {
        var sims = emptyList<Pair<Int, Int>>()
        var default: Int? = null
        while (true) {
            // A failed lookup keeps the last known SIMs: an empty list would send everything to the
            // Rest lane, where messages for a specific SIM fail as "SIM not active".
            try {
                sims = activeSims()
                default = defaultSubscriptionId()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onFailure("sim lookup", e)
            }
            emit(SendLane.forSims(sims, default))
            delay(laneRefreshMs)
        }
    }

    private suspend fun runLane(lane: SendLane) {
        // Re-evaluates whenever the queue changes, and on every tick in case a change notification
        // was missed; collectLatest cancels a pending wait (nothing is claimed while waiting).
        combine(repository.observeEarliestQueued(lane).distinctUntilChanged(), ticks()) { earliest, _ -> earliest }.collectLatest { earliest ->
            if (earliest == null) return@collectLatest
            val wait = earliest - clock()
            if (wait > 0) delay(wait)
            drain(lane)
        }
    }

    private suspend fun drain(lane: SendLane) {
        while (true) {
            val next = repository.nextDue(lane) ?: return
            if (!sender.hasPermission()) {
                // Park until permission is granted; the queue keeps its state.
                delay(PERMISSION_RECHECK_MS)
                continue
            }
            // Plan first: the limiter works per SIM and in SMS parts. A failed plan (e.g. SIM not
            // active) is left to send() to report; it only needs one permit.
            val plan = sender.plan(next)
            // A SIM lane is one window even for messages that name no SIM (default SIM).
            val key = (lane as? SendLane.Sim)?.subscriptionId ?: plan?.subscriptionId ?: next.subscriptionId
            rateLimiter.acquire(key, plan?.parts ?: 1) // cancellable; nothing is claimed yet
            // From here on do not abandon a claimed message half way.
            withContext(NonCancellable) {
                repository.claim(next.id)?.let { sender.send(it) }
            }
        }
    }

    private fun ticks(): Flow<Long> = flow {
        var n = 0L
        while (true) {
            emit(n++)
            delay(recheckMs)
        }
    }

    private suspend fun supervised(name: String, block: suspend () -> Unit): Nothing =
        superviseForever(name, onFailure = onFailure, block = block)

    private companion object {
        const val PERMISSION_RECHECK_MS = 10_000L
        const val LANE_REFRESH_MS = 30_000L
        const val EXPIRE_EVERY_MS = 60_000L
        const val RECHECK_MS = 60_000L
    }
}
