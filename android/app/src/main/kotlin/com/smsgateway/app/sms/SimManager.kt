package com.smsgateway.app.sms

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import kotlinx.serialization.Serializable

@Serializable
data class SimInfo(
    val slot: Int,
    val subscriptionId: Int,
    val carrier: String,
    /** The SIM's own number when Android knows it (many SIMs do not store it). */
    val number: String? = null,
)

/** Lists active SIM subscriptions. Returns an empty list without READ_PHONE_STATE. */
class SimManager(private val context: Context) {

    @SuppressLint("MissingPermission")
    fun activeSims(): List<SimInfo> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val sm = context.getSystemService(SubscriptionManager::class.java) ?: return emptyList()
        return try {
            sm.activeSubscriptionInfoList.orEmpty()
                .map { SimInfo(it.simSlotIndex, it.subscriptionId, (it.carrierName ?: it.displayName)?.toString().orEmpty(), numberOf(sm, it)) }
                .sortedBy { it.slot }
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    /**
     * Reads the SIM's number. Needs READ_PHONE_NUMBERS (Android 11+ for the old field, 13+ for
     * getPhoneNumber); returns null without it, or when the SIM does not store its number.
     */
    @SuppressLint("MissingPermission")
    private fun numberOf(sm: SubscriptionManager, info: SubscriptionInfo): String? {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_NUMBERS) == PackageManager.PERMISSION_GRANTED
        if (!allowed) return null
        return try {
            val n = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                sm.getPhoneNumber(info.subscriptionId)
            } else {
                @Suppress("DEPRECATION") info.number
            }
            n?.trim()?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    /** The system's default SMS subscription, or null if there is none ("ask every time"). */
    fun defaultSmsSubscriptionId(): Int? =
        SubscriptionManager.getDefaultSmsSubscriptionId().takeIf { it != SubscriptionManager.INVALID_SUBSCRIPTION_ID }

    /** Resolves a message's SIM choice. Returns null for "use the system default SIM". */
    fun resolveSubscriptionId(subscriptionId: Int?, slot: Int?): Int? {
        if (subscriptionId != null) return subscriptionId
        if (slot == null) return null
        return activeSims().firstOrNull { it.slot == slot }?.subscriptionId
    }
}
