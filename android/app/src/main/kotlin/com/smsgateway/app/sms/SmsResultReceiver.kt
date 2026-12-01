package com.smsgateway.app.sms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.telephony.SmsMessage
import androidx.core.content.ContextCompat
import com.smsgateway.app.GatewayApp
import kotlinx.coroutines.launch

/**
 * Receives the sent / delivered PendingIntents created by [SmsSender].
 *
 * New PendingIntents reach the instance [register]ed for the life of the process. Android hands a
 * non-ordered broadcast to receivers registered at runtime straight away, while receivers declared in
 * the manifest are queued one at a time in the shared ordered queue, which on some phones (seen on a
 * Samsung M12, Android 13) jams for days behind broadcasts to a dead process. The manifest entry
 * stays for PendingIntents created by older versions; a result that arrives while the process is
 * dead is lost, and [com.smsgateway.app.data.MessageRepository.expireSending] settles the message.
 */
class SmsResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val attempt = intent.getIntExtra(EXTRA_ATTEMPT, -1)
        val resultCode = resultCode
        val container = (context.applicationContext as GatewayApp).container
        val pendingResult = goAsync()
        container.appScope.launch {
            try {
                when (intent.action) {
                    ACTION_SENT -> container.messages.onPartSent(id, attempt, resultCode == Activity.RESULT_OK, resultCode)
                    ACTION_DELIVERED -> container.messages.onPartDelivered(id, attempt, deliveryClass(intent, resultCode))
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun deliveryClass(intent: Intent, resultCode: Int): DeliveryClass {
        if (resultCode != Activity.RESULT_OK) return DeliveryClass.FAILED
        val pdu = intent.getByteArrayExtra("pdu") ?: return DeliveryClass.DELIVERED
        return try {
            DeliveryClass.fromTpStatus(SmsMessage.createFromPdu(pdu, intent.getStringExtra("format")).status)
        } catch (_: Exception) {
            DeliveryClass.DELIVERED
        }
    }

    companion object {
        const val ACTION_SENT = "com.smsgateway.app.SMS_SENT"
        const val ACTION_DELIVERED = "com.smsgateway.app.SMS_DELIVERED"
        const val EXTRA_ID = "id"
        const val EXTRA_ATTEMPT = "attempt"
        const val EXTRA_PART = "part"
        const val EXTRA_COUNT = "count"
        /** Data scheme of the result intents; a runtime filter must name it to match intents with data. */
        const val SCHEME = "sms-gateway"

        /** Call once per process (Application.onCreate). */
        fun register(context: Context) {
            val filter = IntentFilter().apply {
                addAction(ACTION_SENT)
                addAction(ACTION_DELIVERED)
                addDataScheme(SCHEME)
            }
            // NOT_EXPORTED is fine: a PendingIntent is sent with the identity of the app that made it.
            ContextCompat.registerReceiver(context.applicationContext, SmsResultReceiver(), filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }
}
