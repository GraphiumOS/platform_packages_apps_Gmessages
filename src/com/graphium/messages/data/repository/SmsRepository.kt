package com.graphium.messages.data.repository

import android.util.Log
import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Telephony
import android.app.PendingIntent
import android.content.Intent
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import com.graphium.messages.receiver.SmsStatusReceiver
import com.graphium.messages.data.model.Conversation
import com.graphium.messages.data.model.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SmsRepository(private val context: Context) {
    private companion object {
        const val TAG = "GMsg/SmsRepo"
    }

    private val sharedPrefs = context.getSharedPreferences("messages_prefs", Context.MODE_PRIVATE)

    suspend fun getAllConversations(): List<Conversation> = withContext(Dispatchers.IO) {
        val archivedIds = getArchivedThreadIds()
        val pinnedIds = getPinnedThreadIds()
        val conversations = mutableListOf<Conversation>()
        val contentResolver: ContentResolver = context.contentResolver
        val uri = Telephony.Threads.CONTENT_URI.buildUpon()
            .appendQueryParameter("simple", "true")
            .build()
        val cursor = try {
            contentResolver.query(
                uri,
                arrayOf(
                    Telephony.Threads._ID,
                    Telephony.Threads.SNIPPET,
                    Telephony.Threads.DATE,
                    Telephony.Threads.READ,
                    "recipient_ids"
                ),
                null,
                null,
                "${Telephony.Threads.DATE} DESC"
            )
        } catch (_: SecurityException) {
            return@withContext emptyList()
        } catch (_: Exception) {
            return@withContext emptyList()
        }

        cursor?.use {
            val idIndex = it.getColumnIndex(Telephony.Threads._ID)
            val snippetIndex = it.getColumnIndex(Telephony.Threads.SNIPPET)
            val dateIndex = it.getColumnIndex(Telephony.Threads.DATE)
            val readIndex = it.getColumnIndex(Telephony.Threads.READ)
            val recipientIdsIndex = it.getColumnIndex("recipient_ids")

            while (it.moveToNext()) {
                val threadId = it.getLong(idIndex)
                val snippet = it.getString(snippetIndex) ?: ""
                val date = it.getLong(dateIndex)
                val read = it.getInt(readIndex) == 1
                val recipientIds = it.getString(recipientIdsIndex)
                
                val address = (if (!recipientIds.isNullOrEmpty()) {
                    getAddressesForRecipientIds(recipientIds)
                } else null) ?: getAddressForThread(threadId)
                Log.d(TAG, "list thread=$threadId recipient_ids=$recipientIds address=${address?.takeLast(4)?.let { "...$it" }}")
                
                if (address == null || address == "Unknown") continue

                val conversation = Conversation(
                    threadId = threadId,
                    address = address,
                    snippet = snippet,
                    date = date,
                    read = read,
                    contactName = getContactName(address),
                    isArchived = archivedIds.contains(threadId),
                    isPinned = pinnedIds.contains(threadId)
                )
                conversations.add(conversation)
            }
        }
        conversations.distinctBy { it.threadId }
    }

    suspend fun getMessagesForThread(threadId: Long): List<Message> = withContext(Dispatchers.IO) {
        val messages = mutableListOf<Message>()
        messages.addAll(getMmsForThread(threadId))
        val mmsCount = messages.size
        val cursor = try {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                null,
                "${Telephony.Sms.THREAD_ID} = ?",
                arrayOf(threadId.toString()),
                "${Telephony.Sms.DATE} ASC"
            )
        } catch (e: SecurityException) {
            Log.e(TAG, "SMS query denied (READ_SMS / default SMS app?) thread=$threadId", e)
            null
        } catch (e: Exception) {
            Log.e(TAG, "SMS query failed thread=$threadId", e)
            null
        }
        if (cursor == null) Log.e(TAG, "SMS query returned a null cursor thread=$threadId")

        cursor?.use {
            Log.d(TAG, "thread=$threadId sms rows=${it.count} mms=$mmsCount")
            val idIndex = it.getColumnIndex(Telephony.Sms._ID)
            val bodyIndex = it.getColumnIndex(Telephony.Sms.BODY)
            val dateIndex = it.getColumnIndex(Telephony.Sms.DATE)
            val typeIndex = it.getColumnIndex(Telephony.Sms.TYPE)
            val addressIndex = it.getColumnIndex(Telephony.Sms.ADDRESS)

            while (it.moveToNext()) {
                val smsType = it.getInt(typeIndex)
                // Drafts aren't part of the conversation.
                if (smsType == Telephony.Sms.MESSAGE_TYPE_DRAFT) continue
                messages.add(
                    Message(
                        id = it.getLong(idIndex),
                        address = it.getString(addressIndex).orEmpty(),
                        body = it.getString(bodyIndex).orEmpty(),
                        date = it.getLong(dateIndex),
                        // Outbox, queued and failed messages are shown as sent, with a status.
                        type = if (smsType == Telephony.Sms.MESSAGE_TYPE_INBOX) 1 else 2,
                        read = 1,
                        threadId = threadId,
                        status = when (smsType) {
                            Telephony.Sms.MESSAGE_TYPE_OUTBOX,
                            Telephony.Sms.MESSAGE_TYPE_QUEUED -> Message.STATUS_PENDING
                            Telephony.Sms.MESSAGE_TYPE_FAILED -> Message.STATUS_FAILED
                            else -> Message.STATUS_SENT
                        }
                    )
                )
            }
        }
        messages.sortBy { it.date }
        Log.d(TAG, "thread=$threadId loaded total=${messages.size} (mms=$mmsCount)")
        messages
    }

    /**
     * MMS of a thread, with their text. Attachments are shown as a placeholder. MMS ids are
     * negated, so that they never collide with SMS ids.
     */
    private fun getMmsForThread(threadId: Long): List<Message> {
        val result = mutableListOf<Message>()
        val cursor = try {
            context.contentResolver.query(
                Telephony.Mms.CONTENT_URI,
                arrayOf(Telephony.Mms._ID, Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX),
                "${Telephony.Mms.THREAD_ID} = ?",
                arrayOf(threadId.toString()),
                null
            )
        } catch (e: Exception) {
            null
        } ?: return result
        cursor.use {
            while (it.moveToNext()) {
                val id = it.getLong(0)
                val box = it.getInt(2)
                if (box == Telephony.Mms.MESSAGE_BOX_DRAFTS) continue
                val (text, hasAttachment) = getMmsText(id)
                val body = buildString {
                    append(text)
                    if (hasAttachment) {
                        if (isNotEmpty()) append('\n')
                        append(context.getString(com.graphium.messages.R.string.mms_attachment))
                    }
                }
                result.add(
                    Message(
                        id = -id,
                        address = getMmsAddress(id).orEmpty(),
                        body = body,
                        // MMS dates are in seconds.
                        date = it.getLong(1) * 1000,
                        type = if (box == Telephony.Mms.MESSAGE_BOX_INBOX) 1 else 2,
                        read = 1,
                        threadId = threadId,
                        status = when (box) {
                            Telephony.Mms.MESSAGE_BOX_OUTBOX -> Message.STATUS_PENDING
                            Telephony.Mms.MESSAGE_BOX_FAILED -> Message.STATUS_FAILED
                            else -> Message.STATUS_SENT
                        }
                    )
                )
            }
        }
        return result
    }

    private fun getMmsText(mmsId: Long): Pair<String, Boolean> {
        val text = StringBuilder()
        var hasAttachment = false
        runCatching {
            context.contentResolver.query(
                Uri.parse("content://mms/part"),
                arrayOf(Telephony.Mms.Part.CONTENT_TYPE, Telephony.Mms.Part.TEXT),
                "${Telephony.Mms.Part.MSG_ID} = ?",
                arrayOf(mmsId.toString()),
                null
            )?.use {
                while (it.moveToNext()) {
                    when (val ct = it.getString(0)) {
                        "text/plain" -> {
                            if (text.isNotEmpty()) text.append('\n')
                            text.append(it.getString(1).orEmpty())
                        }
                        "application/smil" -> {}
                        else -> if (ct != null) hasAttachment = true
                    }
                }
            }
        }
        return text.toString() to hasAttachment
    }

    private fun getMmsAddress(mmsId: Long): String? = runCatching {
        // Type 137 is the sender (PduHeaders.FROM).
        context.contentResolver.query(
            Uri.parse("content://mms/$mmsId/addr"),
            arrayOf(Telephony.Mms.Addr.ADDRESS),
            "${Telephony.Mms.Addr.TYPE} = 137",
            null, null
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    /**
     * Sends an SMS from the default SMS subscription. As the default SMS app, this app writes
     * the message to the provider itself: to the outbox first, then SmsStatusReceiver moves it
     * to sent or failed when the radio reports the result. Long messages are sent as one
     * multipart SMS. Blocking: call it off the main thread.
     */
    fun sendMessage(address: String, message: String) {
        val subId = SubscriptionManager.getDefaultSmsSubscriptionId()
        Log.d(TAG, "send: to=...${address.takeLast(4)} len=${message.length} subId=$subId")
        val smsManager = if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            context.getSystemService(SmsManager::class.java).createForSubscriptionId(subId)
        } else {
            context.getSystemService(SmsManager::class.java)
        }

        val values = android.content.ContentValues().apply {
            put(Telephony.Sms.ADDRESS, address)
            put(Telephony.Sms.BODY, message)
            put(Telephony.Sms.DATE, System.currentTimeMillis())
            put(Telephony.Sms.READ, 1)
            put(Telephony.Sms.SEEN, 1)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_OUTBOX)
            if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                put(Telephony.Sms.SUBSCRIPTION_ID, subId)
            }
        }
        val uri = runCatching {
            context.contentResolver.insert(Telephony.Sms.Outbox.CONTENT_URI, values)
        }.onFailure { Log.e(TAG, "send: outbox insert threw", it) }.getOrNull()
        Log.d(TAG, "send: outbox uri=$uri")
        if (uri == null) Log.e(TAG, "send: outbox insert returned null, the message will not show in the thread")

        val parts = smsManager.divideMessage(message)
        Log.d(TAG, "send: parts=${parts.size}")
        val sentIntents = ArrayList<PendingIntent>()
        for (i in parts.indices) {
            val intent = Intent(context, SmsStatusReceiver::class.java).apply {
                action = SmsStatusReceiver.ACTION_SMS_SENT
                data = uri
                putExtra(SmsStatusReceiver.EXTRA_PART, i)
                putExtra(SmsStatusReceiver.EXTRA_PART_COUNT, parts.size)
            }
            // Mutable: the radio adds the result and error code.
            sentIntents.add(PendingIntent.getBroadcast(context, (uri?.lastPathSegment?.toIntOrNull() ?: 0) * 64 + i,
                intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE))
        }
        try {
            smsManager.sendMultipartTextMessage(address, null, parts, sentIntents, null)
            Log.d(TAG, "send: handed to the radio")
        } catch (e: Exception) {
            Log.e(TAG, "send: sendMultipartTextMessage threw", e)
            // E.g. no service, airplane mode, an invalid address.
            uri?.let { markFailed(it) }
        }
    }

    private fun markFailed(uri: Uri) {
        val values = android.content.ContentValues().apply {
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_FAILED)
        }
        runCatching { context.contentResolver.update(uri, values, null, null) }
            .onSuccess { Log.w(TAG, "markFailed uri=$uri rows=$it") }
            .onFailure { Log.e(TAG, "markFailed threw", it) }
    }

    suspend fun deleteMessage(messageId: Long) = withContext(Dispatchers.IO) {
        // Negative ids are MMS, see getMmsForThread.
        val uri = if (messageId < 0) Uri.parse("content://mms/${-messageId}")
        else Uri.parse("content://sms/$messageId")
        runCatching { context.contentResolver.delete(uri, null, null) }
    }

    suspend fun deleteThread(threadId: Long) = withContext(Dispatchers.IO) {
        // SMS and MMS of the thread.
        val uri = Uri.parse("content://mms-sms/conversations/$threadId")
        runCatching { context.contentResolver.delete(uri, null, null) }
    }

    suspend fun markThreadAsRead(threadId: Long) = withContext(Dispatchers.IO) {
        val values = android.content.ContentValues().apply {
            put(Telephony.Sms.READ, 1)
        }
        runCatching {
            context.contentResolver.update(
                Telephony.Sms.CONTENT_URI,
                values,
                "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = 0",
                arrayOf(threadId.toString())
            )
        }
        
        val mmsValues = android.content.ContentValues().apply {
            put(Telephony.Mms.READ, 1)
        }
        runCatching {
            context.contentResolver.update(
                Telephony.Mms.CONTENT_URI,
                mmsValues,
                "${Telephony.Mms.THREAD_ID} = ? AND ${Telephony.Mms.READ} = 0",
                arrayOf(threadId.toString())
            )
        }
    }

    private fun getAddressForThread(threadId: Long): String? = runCatching {
        // Try SMS first
        val smsCursor = context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS),
            "${Telephony.Sms.THREAD_ID} = ?",
            arrayOf(threadId.toString()),
            "${Telephony.Sms.DATE} DESC"
        )
        smsCursor?.use {
            if (it.moveToFirst()) {
                val addr = it.getString(0)
                if (!addr.isNullOrBlank() && addr != "Unknown") return@runCatching addr
            }
        }

        // Try MMS if SMS fails
        val mmsCursor = context.contentResolver.query(
            Telephony.Mms.CONTENT_URI,
            arrayOf(Telephony.Mms._ID),
            "${Telephony.Mms.THREAD_ID} = ?",
            arrayOf(threadId.toString()),
            "${Telephony.Mms.DATE} DESC"
        )
        mmsCursor?.use {
            if (it.moveToFirst()) {
                val mmsId = it.getLong(0)
                val addrUri = Uri.parse("content://mms/$mmsId/addr")
                context.contentResolver.query(addrUri, arrayOf("address"), null, null, null)?.use { addrCursor ->
                    while (addrCursor.moveToNext()) {
                        val addr = addrCursor.getString(0)
                        if (!addr.isNullOrBlank() && addr != "Unknown") return@runCatching addr
                    }
                }
            }
        }
        null
    }.getOrNull()

    private fun getAddressesForRecipientIds(recipientIds: String): String? {
        val ids = recipientIds.split(Regex("[ ,]+")).map { it.trim() }.filter { it.isNotEmpty() }
        val addresses = ids.mapNotNull { canonicalAddress(it) }
        Log.d(TAG, "recipient_ids='$recipientIds' -> ${addresses.size}/${ids.size} resolved")
        return if (addresses.isEmpty()) null else addresses.joinToString(", ")
    }

    /** The phone number or sender of a canonical recipient id. */
    private fun canonicalAddress(id: String): String? {
        // One row by id: this is how the platform's own messaging app reads it.
        val single = runCatching {
            context.contentResolver.query(
                Uri.parse("content://mms-sms/canonical-address/$id"),
                arrayOf("address"), null, null, null
            )?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.onFailure { Log.e(TAG, "canonical-address/$id threw", it) }.getOrNull()
        if (!single.isNullOrBlank()) return single

        val filtered = runCatching {
            context.contentResolver.query(
                Uri.parse("content://mms-sms/canonical-addresses"),
                arrayOf("_id", "address"), "_id = ?", arrayOf(id), null
            )?.use { c ->
                // Only the row of this id: never trust the filter alone.
                var found: String? = null
                while (c.moveToNext()) if (c.getString(0) == id) { found = c.getString(1); break }
                found
            }
        }.onFailure { Log.e(TAG, "canonical-addresses _id=$id threw", it) }.getOrNull()
        if (filtered.isNullOrBlank()) Log.w(TAG, "no canonical address for recipient id $id")
        return filtered?.takeIf { it.isNotBlank() }
    }

    fun getContactName(phoneNumber: String): String? {
        if (phoneNumber.isBlank() || phoneNumber == "Unknown") return null
        if (phoneNumber.contains(",")) {
            return phoneNumber.split(",").joinToString(", ") { 
                getSingleContactName(it.trim()) ?: it.trim() 
            }
        }
        return getSingleContactName(phoneNumber)
    }

    private fun getSingleContactName(phoneNumber: String): String? {
        if (phoneNumber.isBlank() || phoneNumber == "Unknown") return null
        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(phoneNumber)
        )
        val projection = arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME)
        return try {
            context.contentResolver.query(uri, projection, null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    fun getOrCreateThreadId(address: String): Long {
        return try {
            Telephony.Threads.getOrCreateThreadId(context, address)
        } catch (e: Exception) {
            -1L
        }
    }

    fun archiveThread(threadId: Long) {
        val archivedIds = getArchivedThreadIds().toMutableSet()
        archivedIds.add(threadId)
        sharedPrefs.edit().putStringSet("archived_threads", archivedIds.map { it.toString() }.toSet()).apply()
    }

    fun pinThread(threadId: Long) {
        val ids = getPinnedThreadIds().toMutableSet()
        ids.add(threadId)
        sharedPrefs.edit().putStringSet("pinned_threads", ids.map { it.toString() }.toSet()).apply()
    }

    fun unpinThread(threadId: Long) {
        val ids = getPinnedThreadIds().toMutableSet()
        ids.remove(threadId)
        sharedPrefs.edit().putStringSet("pinned_threads", ids.map { it.toString() }.toSet()).apply()
    }

    private fun getPinnedThreadIds(): Set<Long> =
        sharedPrefs.getStringSet("pinned_threads", emptySet())
            ?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()

    fun unarchiveThread(threadId: Long) {
        val archivedIds = getArchivedThreadIds().toMutableSet()
        archivedIds.remove(threadId)
        sharedPrefs.edit().putStringSet("archived_threads", archivedIds.map { it.toString() }.toSet()).apply()
    }

    private fun getArchivedThreadIds(): Set<Long> {
        return sharedPrefs.getStringSet("archived_threads", emptySet())
            ?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
    }
}