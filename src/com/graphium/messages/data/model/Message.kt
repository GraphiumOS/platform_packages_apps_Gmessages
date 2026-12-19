package com.graphium.messages.data.model

data class Message(
    val id: Long,
    val address: String,
    val body: String,
    val date: Long,
    val type: Int, // 1 for inbox, 2 for sent
    val read: Int,
    val threadId: Long,
    val contactName: String? = null,
    val isScheduled: Boolean = false,
    /** For sent messages: [STATUS_SENT], [STATUS_PENDING] or [STATUS_FAILED]. */
    val status: Int = STATUS_SENT
) {
    companion object {
        const val STATUS_SENT = 0
        const val STATUS_PENDING = 1
        const val STATUS_FAILED = 2
    }
}

data class Conversation(
    val threadId: Long,
    val address: String,
    val snippet: String,
    val date: Long,
    val read: Boolean,
    var contactName: String? = null,
    val isArchived: Boolean = false,
    val isPinned: Boolean = false
)