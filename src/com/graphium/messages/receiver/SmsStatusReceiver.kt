package com.graphium.messages.receiver

import android.util.Log
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.Telephony

/**
 * Result of sending an SMS (see SmsRepository.sendMessage): moves the message from the outbox
 * to sent, or to failed if any part of it failed.
 */
class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SMS_SENT) return
        val uri = intent.data ?: run {
            Log.w(TAG, "sent result without a message uri (outbox insert failed?) resultCode=$resultCode")
            return
        }
        val part = intent.getIntExtra(EXTRA_PART, 0)
        val count = intent.getIntExtra(EXTRA_PART_COUNT, 1)
        Log.d(TAG, "sent result uri=$uri part=${part + 1}/$count resultCode=$resultCode " +
            "(${if (resultCode == Activity.RESULT_OK) "OK" else "FAILED"}) errorCode=${intent.getIntExtra("errorCode", -1)}")

        val values = ContentValues()
        if (resultCode != Activity.RESULT_OK) {
            values.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_FAILED)
            values.put(Telephony.Sms.ERROR_CODE, intent.getIntExtra("errorCode", resultCode))
            val rows = context.contentResolver.update(uri, values, null, null)
            Log.w(TAG, "marked failed rows=$rows")
        } else if (part == count - 1) {
            values.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT)
            // Not if an earlier part failed.
            val rows = context.contentResolver.update(uri, values,
                "${Telephony.Sms.TYPE} != ${Telephony.Sms.MESSAGE_TYPE_FAILED}", null)
            Log.d(TAG, "marked sent rows=$rows")
        }
    }

    companion object {
        private const val TAG = "GMsg/SmsStatus"
        const val ACTION_SMS_SENT = "com.graphium.messages.SMS_SENT"
        const val EXTRA_PART = "part"
        const val EXTRA_PART_COUNT = "part_count"
    }
}
