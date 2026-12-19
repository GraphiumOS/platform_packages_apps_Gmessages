package com.graphium.messages.data.repository

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.graphium.messages.receiver.ScheduledSmsReceiver
import com.graphium.messages.data.model.Message
import org.json.JSONArray
import org.json.JSONObject

/**
 * Scheduled messages. Each one has an exact alarm (ScheduledSmsReceiver sends it): a delayed
 * WorkManager job is not exact, and Doze can postpone it by hours.
 */
class ScheduledMessageRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("scheduled_messages", Context.MODE_PRIVATE)

    /** Saves a message and sets its alarm. */
    fun schedule(message: Message) {
        saveScheduledMessage(message)
        setAlarm(message)
    }

    /** Sets the alarms again: alarms don't survive a reboot or an app update. */
    fun rescheduleAll() {
        getScheduledMessages().forEach { setAlarm(it) }
    }

    private fun setAlarm(message: Message) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        // A message whose time passed while the device was off is sent right away.
        val at = maxOf(message.date, System.currentTimeMillis() + 1000)
        val pi = pendingIntent(message.id)
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    private fun pendingIntent(id: Long): PendingIntent {
        val intent = Intent(context, ScheduledSmsReceiver::class.java).apply {
            action = ScheduledSmsReceiver.ACTION_SEND_SCHEDULED + "." + id
            putExtra(ScheduledSmsReceiver.EXTRA_MESSAGE_ID, id)
        }
        return PendingIntent.getBroadcast(context, (id xor (id ushr 32)).toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun saveScheduledMessage(message: Message) {
        val messages = getScheduledMessages().toMutableList()
        messages.add(message)
        saveMessages(messages)
    }

    fun getScheduledMessages(): List<Message> {
        val json = prefs.getString("messages", null) ?: return emptyList()
        val array = JSONArray(json)
        val list = mutableListOf<Message>()
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            list.add(Message(
                id = obj.getLong("id"),
                address = obj.getString("address"),
                body = obj.getString("body"),
                date = obj.getLong("date"),
                type = obj.getInt("type"),
                read = obj.getInt("read"),
                threadId = obj.getLong("threadId"),
                contactName = if (obj.isNull("contactName")) null else obj.getString("contactName"),
                isScheduled = true
            ))
        }
        return list
    }

    /** Removes a scheduled message and cancels its alarm. */
    fun removeScheduledMessage(id: Long) {
        val messages = getScheduledMessages().filter { it.id != id }
        saveMessages(messages)
        context.getSystemService(AlarmManager::class.java).cancel(pendingIntent(id))
    }

    private fun saveMessages(messages: List<Message>) {
        val array = JSONArray()
        messages.forEach { msg ->
            val obj = JSONObject()
            obj.put("id", msg.id)
            obj.put("address", msg.address)
            obj.put("body", msg.body)
            obj.put("date", msg.date)
            obj.put("type", msg.type)
            obj.put("read", msg.read)
            obj.put("threadId", msg.threadId)
            obj.put("contactName", msg.contactName)
            array.put(obj)
        }
        // commit: the receiver that sends a message may finish right after.
        prefs.edit().putString("messages", array.toString()).commit()
    }
}
