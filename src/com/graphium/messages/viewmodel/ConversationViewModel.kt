package com.graphium.messages.viewmodel

import android.util.Log
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.graphium.messages.data.model.Message
import com.graphium.messages.data.repository.SmsRepository
import com.graphium.messages.data.repository.ScheduledMessageRepository
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

class ConversationViewModel(private val repository: SmsRepository) : ViewModel() {
    private companion object {
        const val TAG = "GMsg/ConvVM"
    }

    private val _messages = MutableLiveData<List<Message>>()
    val messages: LiveData<List<Message>> = _messages

    private var currentThreadId: Long = -1L
    private var scheduledRepo: ScheduledMessageRepository? = null

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            Log.d(TAG, "provider changed, thread=$currentThreadId")
            if (currentThreadId != -1L) {
                loadMessages(currentThreadId)
            }
        }
    }

    fun registerObserver(context: Context, threadId: Long) {
        currentThreadId = threadId
        scheduledRepo = ScheduledMessageRepository(context)
        context.contentResolver.registerContentObserver(
            Telephony.Sms.CONTENT_URI,
            true,
            observer
        )
        // MMS too: received MMS and their download.
        context.contentResolver.registerContentObserver(
            Telephony.Mms.CONTENT_URI,
            true,
            observer
        )
    }

    fun unregisterObserver(context: Context) {
        context.contentResolver.unregisterContentObserver(observer)
        currentThreadId = -1L
    }

    fun loadMessages(threadId: Long) {
        currentThreadId = threadId
        Log.d(TAG, "loadMessages thread=$threadId")
        viewModelScope.launch {
            val systemMessages = repository.getMessagesForThread(threadId)
            val scheduledMessages = scheduledRepo?.getScheduledMessages()?.filter { it.threadId == threadId } ?: emptyList()
            
            val allMessages = (systemMessages + scheduledMessages).sortedBy { it.date }
            Log.d(TAG, "posting thread=$threadId system=${systemMessages.size} scheduled=${scheduledMessages.size}")
            _messages.value = allMessages
        }
    }

    fun sendMessage(address: String, body: String, threadId: Long) {
        Log.d(TAG, "sendMessage thread=$threadId len=${body.length}")
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repository.sendMessage(address, body) }
            // The provider observer reloads again when the message is sent or fails.
            loadMessages(threadId)
        }
    }

    fun deleteMessage(message: Message, threadId: Long) {
        viewModelScope.launch {
            if (message.isScheduled) {
                // Also cancels its alarm.
                scheduledRepo?.removeScheduledMessage(message.id)
            } else {
                repository.deleteMessage(message.id)
            }
            loadMessages(threadId)
        }
    }

    fun deleteThread(threadId: Long) {
        viewModelScope.launch {
            repository.deleteThread(threadId)
            _messages.value = emptyList()
        }
    }

    fun markAsRead(threadId: Long) {
        viewModelScope.launch {
            repository.markThreadAsRead(threadId)
            loadMessages(threadId)
        }
    }
}