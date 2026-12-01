package com.smsgateway.app.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.smsgateway.app.GatewayApp
import kotlinx.coroutines.launch

/**
 * Brings [GatewayService] back when the system or an OEM battery manager kills it while the user has
 * it switched on. START_STICKY alone is not enough: many phones never restart a killed service, or
 * only after a long delay.
 *
 * A self-rescheduling alarm checks every [INTERVAL_MS] (it fires in Doze maintenance windows too).
 * Starting a foreground service from the background is only allowed for apps exempt from battery
 * optimisation (Android 12+), which a gateway phone should be anyway; the Home screen asks for it.
 * The switch in the app is the only thing that turns the gateway off: [ensureRunning] does nothing
 * once the user switched it off.
 */
object KeepAlive {
    private const val TAG = "KeepAlive"
    const val INTERVAL_MS = 15 * 60_000L
    /** After a swipe-away or unexpected stop: soon, but not in a tight loop. */
    const val SOON_MS = 10_000L

    /** (Re)arms the watchdog alarm; the same PendingIntent replaces any earlier one. */
    fun schedule(context: Context, delayMs: Long = INTERVAL_MS) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        try {
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + delayMs, pendingIntent(context))
        } catch (e: Exception) {
            Log.w(TAG, "Could not schedule watchdog", e)
        }
    }

    /** Starts the service if the user has it switched on and it is not running in this process. */
    suspend fun ensureRunning(context: Context) {
        val app = context.applicationContext
        val container = (app as GatewayApp).container
        if (!container.settings.current().serviceEnabled) return
        schedule(app)
        if (GatewayService.running.value) return
        try {
            GatewayService.start(app)
        } catch (e: Exception) {
            // ForegroundServiceStartNotAllowedException (Android 12+, not battery-exempt) and the like:
            // the next alarm, a reboot or opening the app tries again.
            Log.w(TAG, "Could not start gateway service", e)
        }
    }

    private fun pendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, 0, Intent(context, KeepAliveReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}

/** Watchdog alarm target, see [KeepAlive]. */
class KeepAliveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as GatewayApp).container
        val pending = goAsync()
        container.appScope.launch {
            try {
                KeepAlive.ensureRunning(context)
            } finally {
                pending.finish()
            }
        }
    }
}
