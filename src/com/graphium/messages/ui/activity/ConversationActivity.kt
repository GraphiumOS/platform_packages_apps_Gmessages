package com.graphium.messages.ui.activity

import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.BlockedNumberContract
import android.provider.ContactsContract
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Forward
import androidx.compose.material.icons.rounded.MarkChatRead
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.ScheduleSend
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sms
import com.graphium.messages.ui.components.MessageLink
import com.graphium.messages.ui.components.MessageLinkType
import com.graphium.messages.ui.components.MessageLinks
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.graphium.messages.R
import com.graphium.messages.data.model.Message
import com.graphium.messages.data.repository.ScheduledMessageRepository
import com.graphium.messages.data.repository.SmsRepository
import com.graphium.messages.receiver.OtpDetector
import com.graphium.messages.receiver.SmsReceiver
import com.graphium.messages.ui.components.MessageAvatar
import com.graphium.messages.ui.components.MessagesCircleIconButton
import com.graphium.messages.ui.components.MessagesGradientBackground
import com.graphium.messages.ui.components.ScheduleDateTimeFlow
import com.graphium.messages.ui.components.segmentedCardShape
import com.graphium.messages.ui.theme.GraphiumMessagesTheme
import com.graphium.messages.ui.theme.MessagesPrefs
import com.graphium.messages.viewmodel.ConversationViewModel
import com.graphium.messages.viewmodel.ViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class ConversationActivity : ComponentActivity() {

    private lateinit var viewModel: ConversationViewModel

    private var address: String = ""
    private var contactName: String? = null
    private var resolvedThreadId: Long = -1L

    private var messagesState by mutableStateOf<List<Message>>(emptyList())
    private var draftText by mutableStateOf("")
    private var scheduledTimeMillis by mutableStateOf<Long?>(null)
    private var isBlocked by mutableStateOf(false)
    private var canBlock by mutableStateOf(false)
    private var showSchedulePicker by mutableStateOf(false)
    private var showDeleteThreadConfirm by mutableStateOf(false)
    private var actionMessage by mutableStateOf<Message?>(null)
    private var linkMenu by mutableStateOf<MessageLink?>(null)

    private val contactPickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val contactUri = result.data?.data ?: return@registerForActivityResult
            try {
                contentResolver.query(contactUri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME)
                        val idIdx = cursor.getColumnIndex(ContactsContract.Contacts._ID)
                        val name = if (nameIdx != -1) cursor.getString(nameIdx) else ""
                        val cid = if (idIdx != -1) cursor.getString(idIdx) else null
                        if (cid != null) {
                            contentResolver.query(
                                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                                null,
                                "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                                arrayOf(cid),
                                null,
                            )?.use { pc ->
                                if (pc.moveToFirst()) {
                                    val numIdx = pc.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                                    val number = if (numIdx != -1) pc.getString(numIdx) else ""
                                    val snippet = "Contact: $name\nPhone: $number"
                                    draftText = if (draftText.isBlank()) snippet else "$draftText\n$snippet"
                                }
                            }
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
        enableEdgeToEdge()

        val rawThreadId = intent.getLongExtra("thread_id", -1L)
        address = intent.getStringExtra("address") ?: ""
        val repository = SmsRepository(this)
        contactName = intent.getStringExtra("contact_name")?.takeIf { it != "Unknown" && it.isNotBlank() }
            ?: repository.getContactName(address)

        resolvedThreadId = if (rawThreadId == -1L && address.isNotEmpty()) {
            repository.getOrCreateThreadId(address)
        } else {
            rawThreadId
        }

        canBlock = address.isNotEmpty() && address.none { it.isLetter() } &&
            BlockedNumberContract.canCurrentUserBlockNumbers(this)
        if (canBlock) refreshBlockedState()

        if (intent.getBooleanExtra("EXTRA_SHOW_SCHEDULE", false)) {
            showSchedulePicker = true
        }
        intent.getStringExtra("sms_body")?.takeIf { it.isNotBlank() }?.let {
            draftText = it
        }

        viewModel = ViewModelProvider(this, ViewModelFactory(repository))[ConversationViewModel::class.java]
        Log.d("GMsg/ConvUI", "open thread=$resolvedThreadId")
        viewModel.messages.observe(this) { list ->
            Log.d("GMsg/ConvUI", "render ${list.size} messages (thread=$resolvedThreadId)")
            messagesState = list
        }

        viewModel.registerObserver(this, resolvedThreadId)
        viewModel.markAsRead(resolvedThreadId)
        viewModel.loadMessages(resolvedThreadId)
        cancelThreadNotification()

        val isAlphanumeric = address.any { it.isLetter() }
        val isShortCode = address.length <= 6 || (address.all { it.isDigit() } && address.length <= 8)
        val canReply = !(isAlphanumeric || isShortCode)

        setContent {
            GraphiumMessagesTheme(
                themeMode = MessagesPrefs.getThemeMode(this),
                dynamicColor = MessagesPrefs.isDynamicColor(this),
            ) {
                MessagesGradientBackground {
                    ConversationScreen(canReply = canReply)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        cancelThreadNotification()
    }

    private fun cancelThreadNotification() {
        if (address.isNotEmpty()) {
            runCatching {
                getSystemService(NotificationManager::class.java)?.cancel(address.hashCode())
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        viewModel.unregisterObserver(this)
    }

    private fun refreshBlockedState() {
        lifecycleScope.launch {
            isBlocked = withContext(Dispatchers.IO) {
                runCatching { BlockedNumberContract.isBlocked(this@ConversationActivity, address) }.getOrDefault(false)
            }
        }
    }

    private fun toggleBlocked() {
        lifecycleScope.launch {
            val message = withContext(Dispatchers.IO) {
                try {
                    if (BlockedNumberContract.isBlocked(this@ConversationActivity, address)) {
                        BlockedNumberContract.unblock(this@ConversationActivity, address)
                        "Number unblocked"
                    } else {
                        val values = ContentValues().apply {
                            put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, address)
                        }
                        contentResolver.insert(BlockedNumberContract.BlockedNumbers.CONTENT_URI, values)
                        "Number blocked"
                    }
                } catch (e: Exception) {
                    Log.e("ConversationActivity", "Could not change blocked state", e)
                    "Could not change the blocked state"
                }
            }
            Toast.makeText(this@ConversationActivity, message, Toast.LENGTH_SHORT).show()
            refreshBlockedState()
        }
    }

    private fun scheduleMessage(body: String, timeInMillis: Long) {
        if (timeInMillis <= System.currentTimeMillis()) {
            Toast.makeText(this, "Please select a future time", Toast.LENGTH_SHORT).show()
            return
        }
        val scheduledMessage = Message(
            id = System.currentTimeMillis(),
            address = address,
            body = body,
            date = timeInMillis,
            type = 2,
            read = 1,
            threadId = resolvedThreadId,
            contactName = contactName ?: SmsRepository(this).getContactName(address),
            isScheduled = true,
        )
        ScheduledMessageRepository(this).schedule(scheduledMessage)
        if (resolvedThreadId != -1L) {
            viewModel.loadMessages(resolvedThreadId)
        }
        val fmt = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(timeInMillis))
        Toast.makeText(this, "Message scheduled for $fmt", Toast.LENGTH_LONG).show()
    }

    private fun sendOrScheduleDraft() {
        val body = draftText.trim()
        if (body.isEmpty()) return
        val scheduledAt = scheduledTimeMillis
        if (scheduledAt != null) {
            scheduleMessage(body, scheduledAt)
            scheduledTimeMillis = null
        } else {
            viewModel.sendMessage(address, body, resolvedThreadId)
        }
        draftText = ""
    }

    @Composable
    private fun ConversationScreen(canReply: Boolean) {
        val displayTitle = contactName ?: address
        val listState = rememberLazyListState()
        var menuExpanded by remember { mutableStateOf(false) }

        LaunchedEffect(messagesState.size) {
            if (messagesState.isNotEmpty()) {
                listState.animateScrollToItem(messagesState.lastIndex)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
        ) {
            // Expressive top bar
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MessagesCircleIconButton(
                        icon = Icons.Rounded.ArrowBack,
                        contentDescription = "Back",
                        onClick = { finish() },
                        size = 40.dp,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    MessageAvatar(
                        label = displayTitle,
                        size = 40.dp,
                        fontSize = 16.sp,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = displayTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (isBlocked) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                ) {
                                    Text(
                                        text = "Blocked",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                        if (contactName != null && address.isNotBlank() && contactName != address) {
                            Text(
                                text = address,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (address.isNotBlank() && address.none { it.isLetter() }) {
                        MessagesCircleIconButton(
                            icon = Icons.Rounded.Call,
                            contentDescription = "Call",
                            onClick = {
                                runCatching {
                                    startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$address")))
                                }
                            },
                            size = 40.dp,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }

                    Box {
                        MessagesCircleIconButton(
                            icon = Icons.Rounded.MoreVert,
                            contentDescription = "More options",
                            onClick = { menuExpanded = true },
                            size = 40.dp,
                        )
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            if (canReply) {
                                DropdownMenuItem(
                                    text = { Text("Schedule message") },
                                    leadingIcon = { Icon(Icons.Rounded.Schedule, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        showSchedulePicker = true
                                    },
                                )
                            }
                            if (canBlock) {
                                DropdownMenuItem(
                                    text = { Text(if (isBlocked) "Unblock number" else "Block number") },
                                    leadingIcon = { Icon(Icons.Rounded.Block, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        toggleBlocked()
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Mark as read") },
                                leadingIcon = { Icon(Icons.Rounded.MarkChatRead, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    viewModel.markAsRead(resolvedThreadId)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Delete conversation") },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    showDeleteThreadConfirm = true
                                },
                            )
                        }
                    }
                }
            }

            // Message feed
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(
                    items = messagesState,
                    key = { idx, msg -> "${msg.id}_${msg.isScheduled}_$idx" },
                ) { idx, msg ->
                    val prev = messagesState.getOrNull(idx - 1)
                    val showDayHeader = prev == null || !isSameDay(prev.date, msg.date)
                    if (showDayHeader) {
                        DayDividerPill(msg.date)
                    }
                    MessageBubbleRow(
                        message = msg,
                        onClickOrLongClick = { actionMessage = msg },
                        onLinkClick = { link -> linkMenu = link },
                        onCopyOtp = { code ->
                            SmsReceiver.copyCode(this@ConversationActivity, code)
                            Toast.makeText(this@ConversationActivity, R.string.code_copied, Toast.LENGTH_SHORT).show()
                        },
                    )
                }
            }

            // Bottom composer or read-only banner
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                AnimatedVisibility(visible = scheduledTimeMillis != null && canReply) {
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
                                Icon(
                                    imageVector = Icons.Rounded.ScheduleSend,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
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
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Cancel schedule",
                                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (!canReply) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "You can't reply to this sender.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MessagesCircleIconButton(
                            icon = Icons.Rounded.Add,
                            contentDescription = "Attach contact",
                            onClick = {
                                contactPickerLauncher.launch(
                                    Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI),
                                )
                            },
                            size = 46.dp,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        )

                        Surface(
                            shape = RoundedCornerShape(26.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                            modifier = Modifier.weight(1f),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(vertical = 7.dp),
                                ) {
                                    if (draftText.isEmpty()) {
                                        Text(
                                            text = getString(R.string.text_message_hint),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    BasicTextField(
                                        value = draftText,
                                        onValueChange = { draftText = it },
                                        maxLines = 5,
                                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                                            color = MaterialTheme.colorScheme.onSurface,
                                        ),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                IconButton(
                                    onClick = { showSchedulePicker = true },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Schedule,
                                        contentDescription = "Schedule",
                                        tint = if (scheduledTimeMillis != null) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }

                        val canSend = draftText.isNotBlank()
                        Surface(
                            onClick = { sendOrScheduleDraft() },
                            enabled = canSend,
                            shape = CircleShape,
                            color = if (canSend) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            contentColor = if (canSend) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            },
                            modifier = Modifier.size(46.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (scheduledTimeMillis != null) {
                                        Icons.Rounded.ScheduleSend
                                    } else {
                                        Icons.Rounded.Send
                                    },
                                    contentDescription = getString(R.string.send_description),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Schedule date/time picker flow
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

        // The menu of a code, number, address or web link in a message
        linkMenu?.let { link -> LinkMenuSheet(link) { linkMenu = null } }

        // Message actions bottom sheet
        actionMessage?.let { msg ->
            val otp = remember(msg.body) { OtpDetector.find(msg.body) }
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { actionMessage = null },
                sheetState = sheetState,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                val totalRows = if (otp != null) 4 else 3
                var rowIdx = 0
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = "Message options",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                    if (otp != null) {
                        BubbleActionRow(
                            icon = Icons.Rounded.Password,
                            title = "Copy code $otp",
                            shape = segmentedCardShape(rowIdx++, totalRows, outer = 22.dp, inner = 6.dp),
                            onClick = {
                                actionMessage = null
                                SmsReceiver.copyCode(this@ConversationActivity, otp)
                                Toast.makeText(this@ConversationActivity, R.string.code_copied, Toast.LENGTH_SHORT).show()
                            },
                        )
                    }
                    BubbleActionRow(
                        icon = Icons.Rounded.ContentCopy,
                        title = "Copy text",
                        shape = segmentedCardShape(rowIdx++, totalRows, outer = 22.dp, inner = 6.dp),
                        onClick = {
                            actionMessage = null
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Message", msg.body))
                            Toast.makeText(this@ConversationActivity, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                        },
                    )
                    BubbleActionRow(
                        icon = Icons.Rounded.Forward,
                        title = "Forward",
                        shape = segmentedCardShape(rowIdx++, totalRows, outer = 22.dp, inner = 6.dp),
                        onClick = {
                            actionMessage = null
                            val fwd = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, msg.body)
                            }
                            startActivity(Intent.createChooser(fwd, "Forward message"))
                        },
                    )
                    BubbleActionRow(
                        icon = Icons.Rounded.DeleteOutline,
                        title = if (msg.isScheduled) "Cancel scheduled message" else "Delete message",
                        isDestructive = true,
                        shape = segmentedCardShape(rowIdx, totalRows, outer = 22.dp, inner = 6.dp),
                        onClick = {
                            actionMessage = null
                            viewModel.deleteMessage(msg, resolvedThreadId)
                        },
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                }
            }
        }

        if (showDeleteThreadConfirm) {
            AlertDialog(
                onDismissRequest = { showDeleteThreadConfirm = false },
                shape = RoundedCornerShape(28.dp),
                title = { Text("Delete conversation?") },
                text = { Text("Delete all messages with $displayTitle? This cannot be undone.") },
                confirmButton = {
                    Button(
                        onClick = {
                            showDeleteThreadConfirm = false
                            viewModel.deleteThread(resolvedThreadId)
                            finish()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        shape = RoundedCornerShape(50),
                    ) { Text("Delete") }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteThreadConfirm = false }) { Text("Cancel") }
                },
            )
        }
    }

    /** What can be done with a code, number, e-mail address or web link of a message. */
    @Composable
    private fun LinkMenuSheet(link: MessageLink, onDismiss: () -> Unit) {
        val context = this@ConversationActivity
        fun copy(label: String, text: String) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
            Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
        }
        fun launch(intent: Intent) {
            try {
                startActivity(intent)
            } catch (e: Exception) {
                Toast.makeText(context, "No app can open this", Toast.LENGTH_SHORT).show()
            }
        }

        // Title, icon, action: the menu of each type.
        val actions: List<LinkAction> = when (link.type) {
            MessageLinkType.OTP -> listOf(
                LinkAction(Icons.Rounded.Password, "Copy code") {
                    SmsReceiver.copyCode(context, link.value)
                    Toast.makeText(context, R.string.code_copied, Toast.LENGTH_SHORT).show()
                },
            )
            MessageLinkType.URL -> listOf(
                LinkAction(Icons.Rounded.OpenInNew, "Open link") {
                    launch(Intent(Intent.ACTION_VIEW, Uri.parse(MessageLinks.openableUrl(link.value))))
                },
                LinkAction(Icons.Rounded.ContentCopy, "Copy link") { copy("Link", link.value) },
                LinkAction(Icons.Rounded.Share, "Share link") {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, link.value)
                    }
                    launch(Intent.createChooser(send, "Share link"))
                },
            )
            MessageLinkType.EMAIL -> listOf(
                LinkAction(Icons.Rounded.Email, "Send email") {
                    launch(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${link.value}")))
                },
                LinkAction(Icons.Rounded.PersonAdd, "Add to contacts") {
                    launch(
                        Intent(ContactsContract.Intents.Insert.ACTION).apply {
                            type = ContactsContract.RawContacts.CONTENT_TYPE
                            putExtra(ContactsContract.Intents.Insert.EMAIL, link.value)
                        },
                    )
                },
                LinkAction(Icons.Rounded.ContentCopy, "Copy email address") { copy("Email", link.value) },
            )
            MessageLinkType.PHONE -> listOf(
                // The dialer opens with the number: nothing is called until the user presses call.
                LinkAction(Icons.Rounded.Call, "Call") {
                    launch(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(link.value)}")))
                },
                LinkAction(Icons.Rounded.Sms, "Send message") {
                    launch(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(link.value)}")))
                },
                LinkAction(Icons.Rounded.PersonAdd, "Add to contacts") {
                    launch(
                        Intent(ContactsContract.Intents.Insert.ACTION).apply {
                            type = ContactsContract.RawContacts.CONTENT_TYPE
                            putExtra(ContactsContract.Intents.Insert.PHONE, link.value)
                        },
                    )
                },
                LinkAction(Icons.Rounded.ContentCopy, "Copy number") { copy("Number", link.value) },
            )
        }
        val heading = when (link.type) {
            MessageLinkType.OTP -> "Verification code"
            MessageLinkType.URL -> "Web link"
            MessageLinkType.EMAIL -> "Email address"
            MessageLinkType.PHONE -> "Phone number"
        }

        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = heading,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = link.text,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
                actions.forEachIndexed { index, (icon, title, action) ->
                    BubbleActionRow(
                        icon = icon,
                        title = title,
                        shape = segmentedCardShape(index, actions.size, outer = 22.dp, inner = 6.dp),
                        onClick = {
                            onDismiss()
                            action()
                        },
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }
}

@Composable
private fun DayDividerPill(dateMillis: Long) {
    val label = remember(dateMillis) { formatDayLabel(dateMillis) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    }
}

private data class LinkAction(val icon: ImageVector, val title: String, val action: () -> Unit)

@Composable
private fun MessageBubbleRow(
    message: Message,
    onClickOrLongClick: () -> Unit,
    onLinkClick: (MessageLink) -> Unit,
    onCopyOtp: (String) -> Unit,
) {
    val isSent = message.type != 1 || message.isScheduled
    val otp = remember(message.body, isSent) {
        if (!isSent) OtpDetector.find(message.body) else null
    }
    val bubbleShape = if (isSent) {
        RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 22.dp, bottomEnd = 6.dp)
    } else {
        RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 6.dp, bottomEnd = 22.dp)
    }

    val bubbleColor = when {
        message.isScheduled -> MaterialTheme.colorScheme.tertiaryContainer
        isSent && message.status == Message.STATUS_FAILED -> MaterialTheme.colorScheme.errorContainer
        isSent -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val textColor = when {
        message.isScheduled -> MaterialTheme.colorScheme.onTertiaryContainer
        isSent && message.status == Message.STATUS_FAILED -> MaterialTheme.colorScheme.onErrorContainer
        isSent -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }

    val timeStr = remember(message.date) {
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(message.date))
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isSent) Alignment.End else Alignment.Start,
    ) {
        Surface(
            shape = bubbleShape,
            color = bubbleColor,
            modifier = Modifier
                .widthIn(max = 310.dp)
                .clip(bubbleShape)
                .combinedClickable(
                    onClick = onClickOrLongClick,
                    onLongClick = onClickOrLongClick,
                ),
        ) {
            Column(modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp)) {
                if (message.isScheduled) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(bottom = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ScheduleSend,
                            contentDescription = null,
                            tint = textColor,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Scheduled · ${SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault()).format(Date(message.date))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = textColor.copy(alpha = 0.85f),
                        )
                    }
                }
                // Codes, numbers, e-mail addresses and web links are set apart as chips, and each
                // opens its own menu. A tap anywhere else on the text opens the message menu.
                val links = remember(message.body, isSent) {
                    MessageLinks.find(message.body, detectCode = !isSent)
                }
                val chipColor = textColor.copy(alpha = 0.16f)
                val annotated = remember(message.body, links, chipColor) {
                    MessageLinks.annotate(message.body, links, chipColor)
                }
                var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
                Text(
                    text = annotated,
                    style = MaterialTheme.typography.bodyLarge,
                    color = textColor,
                    onTextLayout = { layout = it },
                    modifier = Modifier.pointerInput(links, onClickOrLongClick) {
                        detectTapGestures(
                            onTap = { position ->
                                val offset = layout?.getOffsetForPosition(position)
                                val hit = offset?.let { o -> links.firstOrNull { o >= it.start && o < it.end } }
                                if (hit != null) onLinkClick(hit) else onClickOrLongClick()
                            },
                            onLongPress = { onClickOrLongClick() },
                        )
                    },
                )
            }
        }

        if (otp != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                onClick = { onCopyOtp(otp) },
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "Copy $otp",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (isSent && message.status == Message.STATUS_FAILED) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = "Not sent · $timeStr",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (isSent && message.status == Message.STATUS_PENDING) {
                Text(
                    text = "Sending…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = timeStr,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BubbleActionRow(
    icon: ImageVector,
    title: String,
    shape: androidx.compose.ui.graphics.Shape,
    isDestructive: Boolean = false,
    onClick: () -> Unit,
) {
    val tint = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val textColor = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(14.dp))
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = textColor)
        }
    }
}

private fun isSameDay(a: Long, b: Long): Boolean {
    val ca = Calendar.getInstance().apply { timeInMillis = a }
    val cb = Calendar.getInstance().apply { timeInMillis = b }
    return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) &&
        ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
}

private fun formatDayLabel(millis: Long): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = millis }
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    return when {
        isSameDay(now.timeInMillis, millis) -> "Today"
        isSameDay(yesterday.timeInMillis, millis) -> "Yesterday"
        now.get(Calendar.YEAR) == target.get(Calendar.YEAR) ->
            SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(millis))
        else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(millis))
    }
}
