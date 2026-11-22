package com.smsgateway.app.sms

import android.Manifest
import android.app.Activity
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.IBinder
import android.provider.Telephony
import android.telephony.SmsManager
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat

// Components Android requires before an app can be the default SMS app. The gateway only needs the
// role to keep its sends out of the phone's message history, so these do the minimum.

/** WAP_PUSH_DELIVER (incoming MMS): not supported; the MMS is dropped. */
class MmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        Log.w("MmsReceiver", "MMS received but not supported by the gateway; dropped")
    }
}

/** "Reply with a message" from the incoming-call screen: sends the SMS (not saved to history). */
class RespondViaMessageService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val to = intent?.data?.schemeSpecificPart
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT)
        if (!to.isNullOrBlank() && !text.isNullOrBlank() &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
        ) {
            try {
                val manager = getSystemService(SmsManager::class.java)
                manager.sendMultipartTextMessage(to, null, manager.divideMessage(text), null, null)
            } catch (e: RuntimeException) {
                Log.e("RespondViaMessage", "quick reply failed", e)
            }
        }
        stopSelf(startId)
        return START_NOT_STICKY
    }
}

/** sms:/smsto: links: the gateway has no composer, so say so and close. */
class ComposeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Toast.makeText(this, "This phone is an SMS gateway; composing messages is not supported.", Toast.LENGTH_LONG).show()
        finish()
    }
}
