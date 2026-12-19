package com.graphium.messages.service

import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import android.telephony.TelephonyManager
import android.util.Log
import com.graphium.messages.data.repository.SmsRepository

/**
 * "Respond via message": the quick replies of the incoming call screen. Telecom asks the
 * default SMS app to send the reply without UI.
 */
class HeadlessSmsSendService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != TelephonyManager.ACTION_RESPOND_VIA_MESSAGE) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        val recipients = recipients(intent.data)
        if (text.isNullOrBlank() || recipients.isEmpty()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        Thread {
            try {
                val repository = SmsRepository(this)
                recipients.forEach { repository.sendMessage(it, text) }
            } catch (e: Exception) {
                Log.w(TAG, "Can't send the reply", e)
            } finally {
                stopSelf(startId)
            }
        }.start()
        return START_NOT_STICKY
    }

    /** smsto:+15551234;+15555678 */
    private fun recipients(uri: Uri?): List<String> {
        val ssp = uri?.schemeSpecificPart ?: return emptyList()
        return ssp.substringBefore('?').split(';', ',').map { it.trim() }.filter { it.isNotEmpty() }
    }

    companion object {
        private const val TAG = "HeadlessSmsSendService"
    }
}
