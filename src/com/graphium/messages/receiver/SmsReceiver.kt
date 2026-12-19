package com.graphium.messages.receiver

import android.util.Log
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import androidx.core.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.provider.Telephony
import android.telephony.SubscriptionManager
import androidx.core.app.NotificationCompat
import com.graphium.messages.R
import com.graphium.messages.ui.activity.ConversationActivity

class SmsReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "GMsg/SmsReceiver"
        private const val PREFS = "messages_prefs"
        private const val KEY_HIDE_NOTIFICATION_TEXT = "hide_notification_text"
        private const val KEY_AUTO_COPY_CODES = "auto_copy_codes"

        /** Whether verification codes of new messages go to the clipboard by themselves. */
        fun autoCopiesCodes(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_AUTO_COPY_CODES, false)

        fun setAutoCopiesCodes(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_AUTO_COPY_CODES, enabled).apply()
        }

        /**
         * Puts a verification code on the clipboard, marked sensitive so the clipboard preview
         * hides it. The keyboard then offers it with its Paste button.
         */
        fun copyCode(context: Context, code: String) {
            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                ?: return
            val clip = android.content.ClipData.newPlainText(
                context.getString(R.string.verification_code), code)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                clip.description.extras = android.os.PersistableBundle().apply {
                    putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
            clipboard.setPrimaryClip(clip)
        }

        /** Whether the text of a message is left out of notifications. */
        fun hidesNotificationText(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_HIDE_NOTIFICATION_TEXT, false)

        fun setHidesNotificationText(context: Context, hide: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_HIDE_NOTIFICATION_TEXT, hide).apply()
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        // Only SMS_DELIVER, which is sent to the default SMS app alone. SMS_RECEIVED goes to
        // every app and would duplicate the message.
        Log.d(TAG, "onReceive action=${intent.action}")
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (parts.isNullOrEmpty()) {
            Log.w(TAG, "SMS_DELIVER without any part")
            return
        }

        // A long message arrives as several parts of one intent: it is one message.
        val first = parts[0]
        val address = first.displayOriginatingAddress ?: run {
            Log.w(TAG, "SMS_DELIVER without originating address")
            return
        }
        val body = parts.joinToString("") { it.displayMessageBody ?: "" }
        val subId = intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
            SubscriptionManager.INVALID_SUBSCRIPTION_ID)

        val values = android.content.ContentValues().apply {
            put(Telephony.Sms.ADDRESS, address)
            put(Telephony.Sms.BODY, body)
            put(Telephony.Sms.DATE, System.currentTimeMillis())
            put(Telephony.Sms.DATE_SENT, first.timestampMillis)
            put(Telephony.Sms.READ, 0)
            put(Telephony.Sms.SEEN, 0)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
            first.serviceCenterAddress?.let { put(Telephony.Sms.SERVICE_CENTER, it) }
            if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                put(Telephony.Sms.SUBSCRIPTION_ID, subId)
            }
        }
        val uri = try {
            context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values)
        } catch (e: Exception) {
            Log.e(TAG, "Insert into the inbox threw", e)
            null
        }
        val threadId = getThreadIdByUri(context, uri)
        Log.d(TAG, "stored: parts=${parts.size} bodyLen=${body.length} from=...${address.takeLast(4)} " +
            "subId=$subId uri=$uri threadId=$threadId")
        if (uri == null) Log.e(TAG, "Inbox insert returned null: the message is NOT stored (is this the default SMS app?)")

        val name = com.graphium.messages.data.repository.SmsRepository(context).getContactName(address)
        val code = OtpDetector.find(body)
        if (code != null && autoCopiesCodes(context)) {
            copyCode(context, code)
        }
        Log.d(TAG, "notifying: contactFound=${name != null} otp=${code != null}")
        showNotification(context, address, name ?: address, body, threadId, code)
    }

    private fun getThreadIdByUri(context: Context, uri: android.net.Uri?): Long {
        if (uri == null) return -1
        val cursor = context.contentResolver.query(uri, arrayOf(Telephony.Sms.THREAD_ID), null, null, null)
        return cursor?.use {
            if (it.moveToFirst()) it.getLong(0) else -1
        } ?: -1
    }

    fun showNotification(context: Context, address: String, title: String, body: String,
            threadId: Long, code: String? = null) {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "sms_messages"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, context.getString(R.string.channel_messages), NotificationManager.IMPORTANCE_HIGH).apply {
                enableLights(true)
                lightColor = Color.BLUE
                enableVibration(true)
            }
            notificationManager.createNotificationChannel(channel)
        }

        val notificationId = address.hashCode()

        // Content Intent
        val contentIntent = Intent(context, ConversationActivity::class.java).apply {
            putExtra("address", address)
            putExtra("thread_id", threadId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(context, notificationId, contentIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        // Mark as Read Action
        val markAsReadIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_MARK_AS_READ
            putExtra(NotificationActionReceiver.EXTRA_THREAD_ID, threadId)
            putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val markAsReadPendingIntent = PendingIntent.getBroadcast(context, notificationId + 1, markAsReadIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        // Reply Action
        val remoteInput = RemoteInput.Builder(NotificationActionReceiver.KEY_TEXT_REPLY).setLabel(context.getString(R.string.action_reply)).build()
        val replyIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_REPLY
            putExtra(NotificationActionReceiver.EXTRA_ADDRESS, address)
            putExtra(NotificationActionReceiver.EXTRA_THREAD_ID, threadId)
            putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val replyPendingIntent = PendingIntent.getBroadcast(context, notificationId + 2, replyIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)

        // The text is never shown on a secure lock screen; "Hide message text in notifications"
        // hides it in the notification shade too.
        val newMessage = context.getString(R.string.notification_new_message)
        val hideText = hidesNotificationText(context)
        val publicVersion = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_message)
            .setContentTitle(newMessage)
            .build()

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_message)
            .setContentTitle(title)
            .setStyle(if (hideText) null else NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentText(if (hideText) newMessage else body)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, context.getString(R.string.action_mark_as_read), markAsReadPendingIntent)
            .addAction(
                NotificationCompat.Action.Builder(0, context.getString(R.string.action_reply), replyPendingIntent)
                    .addRemoteInput(remoteInput)
                    .build()
            )

        // A verification code gets its own button, which copies it for the keyboard's Paste.
        if (code != null) {
            val copyIntent = Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_COPY_CODE
                putExtra(NotificationActionReceiver.EXTRA_CODE, code)
            }
            val copyPendingIntent = PendingIntent.getBroadcast(context, notificationId + 3,
                copyIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            builder.addAction(0, context.getString(R.string.action_copy_code, code),
                copyPendingIntent)
        }

        runCatching {
            notificationManager.notify(notificationId, builder.build())
            Log.d(TAG, "notification posted id=$notificationId thread=$threadId")
        }.onFailure { Log.e(TAG, "notify failed", it) }
    }
}