package com.graphium.messages.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.graphium.messages.data.repository.ScheduledMessageRepository

/**
 * Sets the alarms of scheduled messages again after a reboot or an app update, which clear
 * them. Not at LOCKED_BOOT_COMPLETED: scheduled messages are in credential-encrypted storage,
 * which is only available once the user unlocks, and sending needs the unlocked SMS provider.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED ->
                ScheduledMessageRepository(context).rescheduleAll()
        }
    }
}
