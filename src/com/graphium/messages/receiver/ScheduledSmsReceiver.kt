package com.graphium.messages.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.graphium.messages.data.repository.ScheduledMessageRepository
import com.graphium.messages.data.repository.SmsRepository

/** The alarm of a scheduled message went off: sends it. */
class ScheduledSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action?.startsWith(ACTION_SEND_SCHEDULED) != true) return
        val id = intent.getLongExtra(EXTRA_MESSAGE_ID, -1L)
        val pending = goAsync()
        Thread {
            try {
                val scheduled = ScheduledMessageRepository(context)
                val message = scheduled.getScheduledMessages().find { it.id == id }
                if (message != null) {
                    // Removed first, so that it is never sent twice.
                    scheduled.removeScheduledMessage(id)
                    SmsRepository(context).sendMessage(message.address, message.body)
                }
            } catch (e: Exception) {
                Log.w("ScheduledSmsReceiver", "Can't send scheduled message", e)
            } finally {
                pending.finish()
            }
        }.start()
    }

    companion object {
        /** The action ends with the message id. */
        const val ACTION_SEND_SCHEDULED = "com.graphium.messages.SEND_SCHEDULED"
        const val EXTRA_MESSAGE_ID = "message_id"
    }
}
