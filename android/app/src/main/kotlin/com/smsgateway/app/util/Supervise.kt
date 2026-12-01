package com.smsgateway.app.util

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Runs [block] for as long as the caller is active. If it throws (anything but cancellation) or
 * returns, the failure is reported to [onFailure] and [block] runs again after an exponential backoff
 * ([minDelayMs]..[maxDelayMs]). A run that lasted longer than [maxDelayMs] resets the backoff, so a
 * loop that fails once a day restarts quickly instead of waiting out an old backoff.
 *
 * Long-lived loops (queue drain, backend socket) use this so one unexpected exception cannot stop
 * the gateway: an uncaught coroutine exception would otherwise end the loop for good, or crash the app.
 */
suspend fun superviseForever(
    name: String,
    minDelayMs: Long = 1_000,
    maxDelayMs: Long = 60_000,
    clock: () -> Long = System::currentTimeMillis,
    onFailure: (name: String, error: Throwable?) -> Unit = ::logSupervisedFailure,
    block: suspend () -> Unit,
): Nothing {
    var failures = 0
    while (true) {
        val started = clock()
        val error: Throwable? = try {
            block()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e
        }
        onFailure(name, error)
        failures = if (clock() - started > maxDelayMs) 1 else failures + 1
        delay(Backoff.delayMs(failures, minDelayMs, maxDelayMs))
    }
}

/** Default [superviseForever] failure report: Logcat. */
fun logSupervisedFailure(name: String, error: Throwable?) {
    if (error != null) Log.e("Supervise", "$name failed; restarting", error)
    else Log.w("Supervise", "$name returned; restarting")
}
