package com.smsgateway.app.sms

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.provider.Telephony

/**
 * The gateway as the phone's default SMS app (opt-in, meant for a dedicated bulk phone).
 *
 * Android saves every SMS a normal app sends into the shared SMS store, so it shows up in the
 * phone's Messages app. Messages sent by the *default* SMS app are not saved by the system (that
 * app is expected to do it, and the gateway does not), and only the default app may delete from
 * the store. See IncomingSmsReceiver for what happens to received SMS.
 */
object DefaultSmsApp {
    fun isDefault(context: Context): Boolean = Telephony.Sms.getDefaultSmsPackage(context) == context.packageName

    /** Asks the user to make this app the default SMS app. */
    fun requestIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_SMS)
        } else {
            Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
                .putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
        }

    /** Apps cannot give the role away; the user picks another default in system settings. */
    fun settingsIntent(): Intent = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)

    /**
     * Deletes every message in the phone's Sent box (and the outbox / failed folders), i.e. the
     * history left by sends from before the gateway was the default app. Only works while it is the
     * default SMS app. Returns how many were deleted.
     */
    fun clearSentHistory(context: Context): Int {
        if (!isDefault(context)) return 0
        val outgoing = listOf(
            Telephony.Sms.MESSAGE_TYPE_SENT,
            Telephony.Sms.MESSAGE_TYPE_OUTBOX,
            Telephony.Sms.MESSAGE_TYPE_FAILED,
            Telephony.Sms.MESSAGE_TYPE_QUEUED,
        )
        val where = "${Telephony.Sms.TYPE} IN (${outgoing.joinToString(",")})"
        return context.contentResolver.delete(Telephony.Sms.CONTENT_URI, where, null)
    }
}
