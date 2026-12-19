package com.graphium.messages.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SubscriptionManager
import android.util.Log
import com.google.android.mms.pdu.NotificationInd
import com.google.android.mms.pdu.PduHeaders
import com.google.android.mms.pdu.PduParser
import com.graphium.messages.mms.MmsDownloader

/**
 * WAP_PUSH_DELIVER: an MMS notification, sent to the default SMS app alone. The MMS itself is
 * then downloaded from the carrier's MMSC (see MmsDownloader).
 */
class MmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.d(TAG, "onReceive action=${intent.action}")
        if (intent.action != "android.provider.Telephony.WAP_PUSH_DELIVER") return
        val data = intent.getByteArrayExtra("data") ?: run {
            Log.w(TAG, "WAP push without data")
            return
        }
        val subId = intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
            SubscriptionManager.getDefaultSmsSubscriptionId())

        val pdu = try {
            PduParser(data, true).parse()
        } catch (e: Exception) {
            Log.w(TAG, "Can't parse WAP push", e)
            null
        } ?: run {
            Log.w(TAG, "WAP push parsed to null, bytes=${data.size}")
            return
        }
        Log.d(TAG, "pdu type=${pdu.messageType} subId=$subId")

        if (pdu.messageType == PduHeaders.MESSAGE_TYPE_NOTIFICATION_IND) {
            val pending = goAsync()
            Thread {
                try {
                    MmsDownloader.download(context, pdu as NotificationInd, subId)
                } catch (e: Exception) {
                    Log.w(TAG, "MMS download failed to start", e)
                } finally {
                    pending.finish()
                }
            }.start()
        }
        // Delivery and read reports are not shown.
    }

    companion object {
        private const val TAG = "GMsg/MmsReceiver"
    }
}
