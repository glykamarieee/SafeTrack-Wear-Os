package com.safetrack.watch.services.sos

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * SOS auto-dial (chairman's comment, 2026-12-03). After an SOS is sent the watch
 * calls the guardian's number; after escalation (10 unanswered re-alerts) it
 * calls the first emergency contact.
 *
 * A watch can only place a phone call with its own mobile line: the LTE Galaxy
 * Watch (SM-L325F) with an active eSIM. Without a SIM, or without the "Phone"
 * permission, it does nothing and returns false; the SOS push still reaches the
 * guardian over Wi-Fi.
 */
class AutoDialer(private val context: Context) {

    fun canCall(): Boolean {
        val pm = context.packageManager
        if (!pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) return false
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) return false
        val telephony = context.getSystemService(TelephonyManager::class.java) ?: return false
        return telephony.simState == TelephonyManager.SIM_STATE_READY
    }

    /** Places the call. True when the call was started. */
    fun call(number: String, who: String): Boolean {
        val digits = number.filter { it.isDigit() || it == '+' }
        if (digits.isEmpty()) return false
        if (!canCall()) {
            Log.i(TAG, "Not calling $who: no mobile line (eSIM) or no Phone permission")
            return false
        }
        return try {
            val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$digits")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            Log.i(TAG, "Calling $who")
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not call $who", e)
            false
        }
    }

    private companion object {
        const val TAG = "AutoDialer"
    }
}
