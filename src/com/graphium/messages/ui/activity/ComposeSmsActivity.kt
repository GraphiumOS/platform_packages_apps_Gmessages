package com.graphium.messages.ui.activity

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.ScheduleSend
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.graphium.messages.R
import com.graphium.messages.data.model.Message
import com.graphium.messages.data.repository.ScheduledMessageRepository
import com.graphium.messages.data.repository.SmsRepository
import com.graphium.messages.ui.components.MessageAvatar
import com.graphium.messages.ui.components.MessagesCircleIconButton
import com.graphium.messages.ui.components.MessagesGradientBackground
import com.graphium.messages.ui.components.MessagesSearchPill
import com.graphium.messages.ui.components.ScheduleDateTimeFlow
import com.graphium.messages.ui.components.segmentedCardShape
import com.graphium.messages.ui.theme.GraphiumMessagesTheme
import com.graphium.messages.ui.theme.MessagesPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ComposeSmsActivity : ComponentActivity() {

    private data class Recipient(val name: String, val number: String)

    private lateinit var repository: SmsRepository
    private var allContacts by mutableStateOf<List<Recipient>>(emptyList())
    private val selectedRecipients = mutableStateListOf<Recipient>()
    private var toQuery by mutableStateOf("")
    private var messageDraft by mutableStateOf("")
    private var scheduledTimeMillis by mutableStateOf<Long?>(null)
    private var showSchedulePicker by mutableStateOf(false)

    private val pickContactLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val contactUri = result.data?.data ?: return@registerForActivityResult
            try {
                contentResolver.query(contactUri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                        val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                        if (numIdx != -1) {
                            val number = cursor.getString(numIdx) ?: ""
                            val name = if (nameIdx != -1) cursor.getString(nameIdx) ?: number else number
                            val snippet = "Contact: $name ($number)"
                            messageDraft = if (messageDraft.isBlank()) snippet else "$messageDraft\n$snippet"
                        }
                    }
                }
            } catch (_: SecurityException) {
                Toast.makeText(this, "Contacts permission required", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this, "Could not read contact", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = SmsRepository(this)

        if (intent.action == Intent.ACTION_SENDTO ||
            intent.action == Intent.ACTION_VIEW ||
            intent.action == Intent.ACTION_SEND
        ) {
            if (handleExternalIntent()) return
        }

        enableEdgeToEdge()
        if (intent.getBooleanExtra("EXTRA_SHOW_SCHEDULE", false)) {
            showSchedulePicker = true
        }
        loadContactsAsync()

        setContent {
            GraphiumMessagesTheme(
                themeMode = MessagesPrefs.getThemeMode(this),
                dynamicColor = MessagesPrefs.isDynamicColor(this),
            ) {
                MessagesGradientBackground {
                    ComposeScreen()
                }
            }
        }
    }

    private fun handleExternalIntent(): Boolean {
        val action = intent.action
        val data = intent.data
        var address = ""
        if (Intent.ACTION_SENDTO == action || Intent.ACTION_VIEW == action) {
            data?.let {
                if (it.scheme?.startsWith("sms") == true || it.scheme?.startsWith("mms") == true) {
                    address = it.schemeSpecificPart.orEmpty().substringBefore('?')
                }
            }
        } else if (Intent.ACTION_SEND == action) {
            address = intent.getStringExtra("address") ?: intent.getStringExtra(Intent.EXTRA_EMAIL) ?: ""
        }
        val extraBody = intent.getStringExtra("sms_body") ?: intent.getStringExtra(Intent.EXTRA_TEXT)
        if (!extraBody.isNullOrBlank()) {
            messageDraft = extraBody
        }
        if (address.isNotBlank()) {
            val convIntent = Intent(this, ConversationActivity::class.java).apply {
                putExtra("address", address)
                putExtra("contact_name", getContactName(address))
                if (!extraBody.isNullOrBlank()) putExtra("sms_body", extraBody)
            }
            startActivity(convIntent)
            finish()
            return true
        }
        return false
    }

    private fun loadContactsAsync() {
        lifecycleScope.launch {
            allContacts = withContext(Dispatchers.IO) {
                val out = mutableListOf<Recipient>()
                val seen = mutableSetOf<String>()
                runCatching {
                    contentResolver.query(
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        arrayOf(
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                            ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ),
                        null,
                        null,
                        "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC",
                    )?.use { cursor ->
                        val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                        val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                        if (nameIdx != -1 && numIdx != -1) {
                            while (cursor.moveToNext()) {
                                val number = cursor.getString(numIdx) ?: continue
                                val name = cursor.getString(nameIdx) ?: number
                                val key = "$name|${number.replace(Regex("[^0-9+]"), "")}"
                                if (seen.add(key)) {
                                    out.add(Recipient(name, number))
                                }
                            }
                        }
                    }
                }
                out
            }
        }
    }

    private fun isValidNumber(query: String): Boolean {
        val t = query.trim()
        return t.length >= 3 && t.all { it.isDigit() || it == '+' || it == ' ' || it == '-' }
    }

    private fun addRecipient(name: String, number: String) {
        val clean = number.replace(" ", "").replace("-", "")
        if (selectedRecipients.none { it.number == clean }) {
            selectedRecipients.add(Recipient(name, clean))
        }
        toQuery = ""
    }

    private fun getContactName(phoneNumber: String): String? = runCatching {
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(phoneNumber))
        contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    private fun sendOrSchedule() {
        val body = messageDraft.trim()
        if (selectedRecipients.isEmpty()) {
            Toast.makeText(this, "Please select at least one recipient", Toast.LENGTH_SHORT).show()
            return
        }
        if (body.isEmpty()) {
            Toast.makeText(this, "Please enter a message", Toast.LENGTH_SHORT).show()
            return
        }
        val recipients = selectedRecipients.toList()
        val sched = scheduledTimeMillis
        if (sched != null) {
            val schedRepo = ScheduledMessageRepository(this)
            recipients.forEachIndexed { idx, r ->
                val threadId = repository.getOrCreateThreadId(r.number)
                val msg = Message(
                    id = System.currentTimeMillis() + idx,
                    address = r.number,
                    body = body,
                    date = sched,
                    type = 2,
                    read = 1,
                    threadId = threadId,
                    contactName = getContactName(r.number) ?: r.name,
                    isScheduled = true,
                )
                schedRepo.schedule(msg)
            }
            Toast.makeText(this, "Message scheduled for ${recipients.size} recipient${if (recipients.size == 1) "" else "s"}", Toast.LENGTH_SHORT).show()
            finish()
        } else {
            Thread {
                recipients.forEach { r ->
                    repository.sendMessage(r.number, body)
                }
            }.start()
            Toast.makeText(this, "Message sent to ${recipients.size} recipient${if (recipients.size == 1) "" else "s"}", Toast.LENGTH_SHORT).show()
            val intent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(intent)
            finish()
        }
    }

    @Composable
    private fun ComposeScreen() {
        val filtered = remember(allContacts, toQuery) {
            val q = toQuery.trim()
            val list = if (q.isEmpty()) {
                allContacts
            } else {
                allContacts.filter {
                    it.name.contains(q, ignoreCase = true) || it.number.contains(q, ignoreCase = true)
                }
            }.toMutableList()
            if (isValidNumber(q)) {
                val clean = q.replace(" ", "").replace("-", "")
                if (list.none { it.number.replace(" ", "").replace("-", "") == clean }) {
                    list.add(0, Recipient("Send to $q", q))
                }
            }
            list
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MessagesCircleIconButton(
                        icon = Icons.Rounded.ArrowBack,
                        contentDescription = "Back",
                        onClick = { finish() },
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Text(
                        text = getString(R.string.start_chat),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f),
                    )
                    MessagesCircleIconButton(
                        icon = Icons.Rounded.Schedule,
                        contentDescription = "Schedule",
                        onClick = { showSchedulePicker = true },
                        containerColor = if (scheduledTimeMillis != null) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (scheduledTimeMillis != null) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }

                if (selectedRecipients.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        selectedRecipients.forEach { recipient ->
                            Surface(
                                onClick = { selectedRecipients.remove(recipient) },
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = recipient.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Remove",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                MessagesSearchPill(
                    query = toQuery,
                    onQueryChange = { toQuery = it },
                    placeholder = "Type a name or phone number",
                )
            }

            // Contact suggestions list
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                itemsIndexed(filtered) { idx, contact ->
                    val isQuickSend = contact.name.startsWith("Send to ")
                    Surface(
                        onClick = {
                            if (selectedRecipients.isEmpty() && scheduledTimeMillis == null && messageDraft.isBlank()) {
                                // Fast path: open direct 1-on-1 conversation if picking single recipient with empty draft
                                val conv = Intent(this@ComposeSmsActivity, ConversationActivity::class.java).apply {
                                    putExtra("address", contact.number)
                                    putExtra("contact_name", if (isQuickSend) null else contact.name)
                                }
                                startActivity(conv)
                                finish()
                            } else {
                                addRecipient(if (isQuickSend) contact.number else contact.name, contact.number)
                            }
                        },
                        shape = segmentedCardShape(idx, filtered.size),
                        color = if (isQuickSend) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MessageAvatar(
                                label = if (isQuickSend) contact.number else contact.name,
                                size = 42.dp,
                                fontSize = 16.sp,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = contact.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = contact.number,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = {
                                    addRecipient(if (isQuickSend) contact.number else contact.name, contact.number)
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PersonAdd,
                                    contentDescription = "Add to group",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Bottom composer (shown when recipients selected or scheduling)
            AnimatedVisibility(visible = selectedRecipients.isNotEmpty() || scheduledTimeMillis != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    scheduledTimeMillis?.let { ts ->
                        val fmt = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(ts))
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.ScheduleSend, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = getString(R.string.scheduled_for, fmt),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { scheduledTimeMillis = null },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Cancel", tint = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MessagesCircleIconButton(
                            icon = Icons.Rounded.Add,
                            contentDescription = "Attach contact",
                            onClick = {
                                pickContactLauncher.launch(
                                    Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI),
                                )
                            },
                            size = 46.dp,
                        )
                        Surface(
                            shape = RoundedCornerShape(26.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 13.dp),
                            ) {
                                if (messageDraft.isEmpty()) {
                                    Text(
                                        text = getString(R.string.text_message_hint),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                BasicTextField(
                                    value = messageDraft,
                                    onValueChange = { messageDraft = it },
                                    maxLines = 4,
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                                        color = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        val canSend = messageDraft.isNotBlank() && selectedRecipients.isNotEmpty()
                        Surface(
                            onClick = { sendOrSchedule() },
                            enabled = canSend,
                            shape = CircleShape,
                            color = if (canSend) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = if (canSend) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.size(46.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (scheduledTimeMillis != null) Icons.Rounded.ScheduleSend else Icons.Rounded.Send,
                                    contentDescription = getString(R.string.send_description),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showSchedulePicker) {
            ScheduleDateTimeFlow(
                onDismiss = { showSchedulePicker = false },
                onPicked = { pickedMillis ->
                    showSchedulePicker = false
                    if (pickedMillis <= System.currentTimeMillis()) {
                        Toast.makeText(this, "Please select a future time", Toast.LENGTH_SHORT).show()
                    } else {
                        scheduledTimeMillis = pickedMillis
                    }
                },
            )
        }
    }
}
