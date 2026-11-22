package com.smsgateway.app.sms

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import android.telephony.SubscriptionManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.smsgateway.app.MainActivity

/**
 * SMS_DELIVER: only delivered while the gateway is the default SMS app (see [DefaultSmsApp]). The
 * default app owns received SMS, so they are saved to the phone's inbox here (otherwise they would
 * be lost) and shown as a notification, since the gateway has no conversation UI.
 */
class IncomingSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)?.filterNotNull().orEmpty()
        if (parts.isEmpty()) return
        val from = parts.first().displayOriginatingAddress.orEmpty()
        val body = parts.joinToString("") { it.displayMessageBody.orEmpty() }
        val subscriptionId = subscriptionId(intent)
        val pending = goAsync()
        Thread {
            try {
                saveToInbox(context, from, body, parts.first().timestampMillis, subscriptionId)
                notify(context, from, body)
            } catch (e: RuntimeException) {
                Log.e(TAG, "saving incoming SMS failed", e)
            } finally {
                pending.finish()
            }
        }.start()
    }

    private fun subscriptionId(intent: Intent): Int? {
        val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX else "subscription"
        return intent.getIntExtra(key, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
            .takeIf { it != SubscriptionManager.INVALID_SUBSCRIPTION_ID }
    }

    private fun saveToInbox(context: Context, from: String, body: String, sentAt: Long, subscriptionId: Int?) {
        val values = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, from)
            put(Telephony.Sms.BODY, body)
            put(Telephony.Sms.DATE, System.currentTimeMillis())
            put(Telephony.Sms.DATE_SENT, sentAt)
            put(Telephony.Sms.READ, 0)
            put(Telephony.Sms.SEEN, 0)
            subscriptionId?.let { put(Telephony.Sms.SUBSCRIPTION_ID, it) }
        }
        context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values)
    }

    private fun notify(context: Context, from: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Incoming SMS", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(from)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .build()
        NotificationManagerCompat.from(context).notify((from + System.nanoTime()).hashCode(), notification)
    }

    private companion object {
        const val TAG = "IncomingSms"
        const val CHANNEL_ID = "incoming_sms"
    }
}
