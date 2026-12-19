package com.graphium.messages.mms

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.util.Log
import androidx.core.content.FileProvider
import com.google.android.mms.pdu.NotificationInd
import com.google.android.mms.pdu.NotifyRespInd
import com.google.android.mms.pdu.PduComposer
import com.google.android.mms.pdu.PduHeaders
import com.google.android.mms.pdu.PduParser
import com.google.android.mms.pdu.PduPersister
import com.google.android.mms.pdu.RetrieveConf
import com.graphium.messages.data.repository.SmsRepository
import com.graphium.messages.receiver.SmsReceiver
import java.io.File

/**
 * Downloads an MMS with SmsManager.downloadMultimediaMessage, which writes the retrieved PDU to
 * a file this app shares through its FileProvider; stores it with the platform's PduPersister;
 * and acknowledges it to the MMSC with a NotifyResp, without which carriers resend it.
 */
object MmsDownloader {
    private const val TAG = "MmsDownloader"
    private const val AUTHORITY = "com.graphium.messages.mmsfiles"
    private const val PHONE_PACKAGE = "com.android.phone"

    const val ACTION_DOWNLOADED = "com.graphium.messages.MMS_DOWNLOADED"
    private const val EXTRA_FILE = "file"
    private const val EXTRA_SUB_ID = "sub_id"
    private const val EXTRA_TRANSACTION_ID = "transaction_id"

    private fun dir(context: Context) = File(context.cacheDir, "mms").apply { mkdirs() }

    fun download(context: Context, ind: NotificationInd, subId: Int) {
        val location = ind.contentLocation?.let { String(it) } ?: return
        val file = File(dir(context), "download-${System.nanoTime()}.pdu")
        file.createNewFile()
        val uri = FileProvider.getUriForFile(context, AUTHORITY, file)
        context.grantUriPermission(PHONE_PACKAGE, uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)

        val result = Intent(context, MmsDownloadedReceiver::class.java).apply {
            action = ACTION_DOWNLOADED
            putExtra(EXTRA_FILE, file.absolutePath)
            putExtra(EXTRA_SUB_ID, subId)
            putExtra(EXTRA_TRANSACTION_ID, ind.transactionId)
        }
        // Mutable: the result code and extras are added by the MMS service.
        val pi = PendingIntent.getBroadcast(context, file.name.hashCode(), result,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        smsManager(context, subId).downloadMultimediaMessage(context, location, uri, null, pi)
    }

    private fun smsManager(context: Context, subId: Int): SmsManager {
        val sm = context.getSystemService(SmsManager::class.java)
        return if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) sm.createForSubscriptionId(subId) else sm
    }

    /** Called with the download result: stores the MMS and notifies the user. */
    fun onDownloaded(context: Context, resultCode: Int, intent: Intent) {
        val file = File(intent.getStringExtra(EXTRA_FILE) ?: return)
        val subId = intent.getIntExtra(EXTRA_SUB_ID, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        try {
            if (resultCode != Activity.RESULT_OK || !file.exists() || file.length() == 0L) {
                Log.w(TAG, "MMS download failed: $resultCode")
                return
            }
            val pdu = PduParser(file.readBytes(), true).parse()
            if (pdu !is RetrieveConf) {
                Log.w(TAG, "Not an MMS: ${pdu?.messageType}")
                return
            }
            val msgUri = PduPersister.getPduPersister(context)
                .persist(pdu, Telephony.Mms.Inbox.CONTENT_URI, true, true, null)
            val values = ContentValues().apply {
                put(Telephony.Mms.DATE, System.currentTimeMillis() / 1000)
                put(Telephony.Mms.READ, 0)
                put(Telephony.Mms.SEEN, 0)
                if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                    put(Telephony.Mms.SUBSCRIPTION_ID, subId)
                }
            }
            context.contentResolver.update(msgUri, values, null, null)

            acknowledge(context, intent.getByteArrayExtra(EXTRA_TRANSACTION_ID), subId)
            notifyUser(context, msgUri, pdu)
        } catch (e: Exception) {
            Log.w(TAG, "Can't store MMS", e)
        } finally {
            file.delete()
        }
    }

    private fun acknowledge(context: Context, transactionId: ByteArray?, subId: Int) {
        if (transactionId == null) return
        try {
            val resp = NotifyRespInd(PduHeaders.CURRENT_MMS_VERSION, transactionId,
                PduHeaders.STATUS_RETRIEVED)
            val bytes = PduComposer(context, resp).make() ?: return
            val file = File(dir(context), "ack-${System.nanoTime()}.pdu").apply { writeBytes(bytes) }
            val uri = FileProvider.getUriForFile(context, AUTHORITY, file)
            context.grantUriPermission(PHONE_PACKAGE, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            smsManager(context, subId).sendMultimediaMessage(context, uri, null, null, null)
        } catch (e: Exception) {
            Log.w(TAG, "Can't acknowledge MMS", e)
        }
    }

    private fun notifyUser(context: Context, msgUri: Uri, pdu: RetrieveConf) {
        val address = pdu.from?.string ?: return
        var threadId = -1L
        context.contentResolver.query(msgUri, arrayOf(Telephony.Mms.THREAD_ID), null, null, null)?.use {
            if (it.moveToFirst()) threadId = it.getLong(0)
        }
        val text = StringBuilder()
        val body = pdu.body
        var hasAttachment = false
        if (body != null) {
            for (i in 0 until body.partsNum) {
                val part = body.getPart(i)
                val ct = part.contentType?.let { String(it) }
                when (ct) {
                    "text/plain" -> part.data?.let { text.append(String(it)) }
                    "application/smil" -> {}
                    else -> hasAttachment = true
                }
            }
        }
        if (text.isEmpty() && hasAttachment) {
            text.append(context.getString(com.graphium.messages.R.string.mms_attachment))
        }
        val name = SmsRepository(context).getContactName(address) ?: address
        SmsReceiver().showNotification(context, address, name, text.toString(), threadId)
    }
}

class MmsDownloadedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != MmsDownloader.ACTION_DOWNLOADED) return
        val code = resultCode
        val pending = goAsync()
        Thread {
            try {
                MmsDownloader.onDownloaded(context, code, intent)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
