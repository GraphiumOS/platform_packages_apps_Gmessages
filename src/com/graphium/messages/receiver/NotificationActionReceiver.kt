package com.graphium.messages.receiver

import android.app.NotificationManager
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.graphium.messages.data.repository.SmsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class NotificationActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_MARK_AS_READ = "com.graphium.messages.ACTION_MARK_AS_READ"
        const val ACTION_REPLY = "com.graphium.messages.ACTION_REPLY"
        const val ACTION_COPY_CODE = "com.graphium.messages.ACTION_COPY_CODE"
        const val EXTRA_CODE = "extra_code"
        const val EXTRA_THREAD_ID = "extra_thread_id"
        const val EXTRA_ADDRESS = "extra_address"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
        const val KEY_TEXT_REPLY = "key_text_reply"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val threadId = intent.getLongExtra(EXTRA_THREAD_ID, -1)
        val address = intent.getStringExtra(EXTRA_ADDRESS)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        val repository = SmsRepository(context)

        val notificationManager = context.getSystemService(NotificationManager::class.java)
        // goAsync keeps the process alive until the work is done; a bare coroutine scope
        // doesn't, and the reply could be lost.
        when (intent.action) {
            ACTION_COPY_CODE -> {
                val code = intent.getStringExtra(EXTRA_CODE)
                if (!code.isNullOrEmpty()) {
                    SmsReceiver.copyCode(context, code)
                    android.widget.Toast.makeText(context, com.graphium.messages.R.string.code_copied,
                        android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            ACTION_MARK_AS_READ -> {
                if (threadId != -1L) {
                    val pending = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            repository.markThreadAsRead(threadId)
                            if (notificationId != -1) {
                                notificationManager.cancel(notificationId)
                            }
                        } finally {
                            pending.finish()
                        }
                    }
                } else if (notificationId != -1) {
                    notificationManager.cancel(notificationId)
                }
            }
            ACTION_REPLY -> {
                val remoteInput = RemoteInput.getResultsFromIntent(intent)
                val replyText = remoteInput?.getCharSequence(KEY_TEXT_REPLY)?.toString()
                if (address != null && !replyText.isNullOrBlank()) {
                    val pending = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            repository.sendMessage(address, replyText)
                            if (threadId != -1L) {
                                repository.markThreadAsRead(threadId)
                            }
                            notificationManager.cancel(notificationId)
                        } finally {
                            pending.finish()
                        }
                    }
                } else {
                    notificationManager.cancel(notificationId)
                }
            }
        }
    }
}