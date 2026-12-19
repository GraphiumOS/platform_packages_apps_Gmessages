package com.graphium.messages.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.graphium.messages.data.model.Conversation
import com.graphium.messages.data.model.Message
import com.graphium.messages.data.repository.SmsRepository
import com.graphium.messages.data.repository.ScheduledMessageRepository
import kotlinx.coroutines.launch

class MainViewModel(private val repository: SmsRepository) : ViewModel() {

    private val _conversations = MutableLiveData<List<Conversation>>()
    val conversations: LiveData<List<Conversation>> = _conversations

    private val _isLoading = MutableLiveData<Boolean>()
    val isLoading: LiveData<Boolean> = _isLoading

    private val _searchQuery = MutableLiveData<String>("")
    private val _filterCategory = MutableLiveData<String>("All")
    
    private var scheduledRepo: ScheduledMessageRepository? = null

    private val _filteredConversations = MediatorLiveData<List<Conversation>>().apply {
        addSource(_conversations) { list ->
            value = filterConversations(list, _searchQuery.value ?: "", _filterCategory.value ?: "All")
        }
        addSource(_searchQuery) { query ->
            value = filterConversations(_conversations.value ?: emptyList(), query, _filterCategory.value ?: "All")
        }
        addSource(_filterCategory) { category ->
            value = filterConversations(_conversations.value ?: emptyList(), _searchQuery.value ?: "", category)
        }
    }
    val filteredConversations: LiveData<List<Conversation>> = _filteredConversations

    private val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            loadConversations()
        }
    }

    fun initScheduledRepo(context: android.content.Context) {
        scheduledRepo = ScheduledMessageRepository(context)
    }

    fun registerObserver(context: android.content.Context) {
        context.contentResolver.registerContentObserver(
            android.provider.Telephony.MmsSms.CONTENT_URI,
            true,
            observer
        )
    }

    fun unregisterObserver(context: android.content.Context) {
        context.contentResolver.unregisterContentObserver(observer)
    }

    fun loadConversations() {
        viewModelScope.launch {
            _isLoading.value = true
            val systemConversations = repository.getAllConversations()
            val scheduledMessages = scheduledRepo?.getScheduledMessages() ?: emptyList()
            
            val mergedConversations = mergeScheduledMessages(systemConversations, scheduledMessages)
            _conversations.value = mergedConversations.sortedByDescending { it.date }
            _isLoading.value = false
        }
    }

    private fun mergeScheduledMessages(system: List<Conversation>, scheduled: List<Message>): List<Conversation> {
        val result = system.toMutableList()
        val scheduledByAddress = scheduled.groupBy { it.address }
        
        scheduledByAddress.forEach { (address, messages) ->
            val latestScheduled = messages.maxByOrNull { it.date } ?: return@forEach
            // Use a more flexible address matching if needed, but for now exact match
            val existing = result.find { it.address == address }
            
            if (existing != null) {
                if (latestScheduled.date > existing.date) {
                    val index = result.indexOf(existing)
                    result[index] = existing.copy(
                        snippet = "Scheduled: ${latestScheduled.body}",
                        date = latestScheduled.date,
                        read = true,
                        contactName = existing.contactName?.takeIf { it != "Unknown" } 
                            ?: latestScheduled.contactName?.takeIf { it != "Unknown" } 
                            ?: repository.getContactName(address)
                    )
                }
            } else {
                result.add(Conversation(
                    threadId = -1L,
                    address = address,
                    snippet = "Scheduled: ${latestScheduled.body}",
                    date = latestScheduled.date,
                    read = true,
                    contactName = latestScheduled.contactName?.takeIf { it != "Unknown" } 
                        ?: repository.getContactName(address),
                    isArchived = false
                ))
            }
        }
        return result
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setFilterCategory(category: String) {
        _filterCategory.value = category
    }

    fun archiveConversation(threadId: Long) {
        viewModelScope.launch {
            repository.archiveThread(threadId)
            loadConversations()
        }
    }

    fun pinConversation(threadId: Long) {
        viewModelScope.launch {
            repository.pinThread(threadId)
            loadConversations()
        }
    }

    fun unpinConversation(threadId: Long) {
        viewModelScope.launch {
            repository.unpinThread(threadId)
            loadConversations()
        }
    }

    fun unarchiveConversation(threadId: Long) {
        viewModelScope.launch {
            repository.unarchiveThread(threadId)
            loadConversations()
        }
    }

    fun deleteConversation(threadId: Long) {
        viewModelScope.launch {
            repository.deleteThread(threadId)
            loadConversations()
        }
    }

    fun deleteConversations(threadIds: List<Long>) {
        viewModelScope.launch {
            threadIds.forEach { repository.deleteThread(it) }
            loadConversations()
        }
    }

    fun markAsRead(threadId: Long) {
        viewModelScope.launch {
            repository.markThreadAsRead(threadId)
            loadConversations()
        }
    }

    private fun filterConversations(list: List<Conversation>, query: String, category: String): List<Conversation> {
        var filteredList = list

        // Category Filter
        filteredList = when (category) {
            "Unread" -> filteredList.filter { !it.read && !it.isArchived }
            "OTP" -> filteredList.filter { isOtp(it.snippet) && !it.isArchived }
            "Transactions" -> filteredList.filter { isTransaction(it.snippet) && !it.isArchived }
            "Bills" -> filteredList.filter { isBill(it.snippet) && !it.isArchived }
            "Archived" -> filteredList.filter { it.isArchived }
            else -> filteredList.filter { !it.isArchived } // "All"
        }

        // Pinned conversations stay on top; the sort is stable, so the date order is kept
        filteredList = filteredList.sortedByDescending { it.isPinned }

        // Search Query Filter
        if (query.isEmpty()) return filteredList
        return filteredList.filter {
            it.contactName?.contains(query, ignoreCase = true) == true ||
            it.address.contains(query, ignoreCase = true) ||
            it.snippet.contains(query, ignoreCase = true)
        }
    }

    private fun isOtp(text: String): Boolean {
        val otpKeywords = listOf("OTP", "verification code", "code is", "OTP is")
        return otpKeywords.any { text.contains(it, ignoreCase = true) } && text.any { it.isDigit() }
    }

    private fun isTransaction(text: String): Boolean {
        val transKeywords = listOf("debited", "credited", "spent", "paid", "transfer", "bank", "account", "INR", "Rs.")
        return transKeywords.any { text.contains(it, ignoreCase = true) }
    }

    private fun isBill(text: String): Boolean {
        val billKeywords = listOf("bill", "due date", "outstanding", "recharge", "invoice", "statement")
        return billKeywords.any { text.contains(it, ignoreCase = true) }
    }
}