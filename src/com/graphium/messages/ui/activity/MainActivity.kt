package com.graphium.messages.ui.activity

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Telephony
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MarkChatRead
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.ScheduleSend
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import com.graphium.messages.R
import com.graphium.messages.data.model.Conversation
import com.graphium.messages.data.repository.SmsRepository
import com.graphium.messages.receiver.OtpDetector
import com.graphium.messages.receiver.SmsReceiver
import com.graphium.messages.ui.components.MessageAvatar
import com.graphium.messages.ui.components.MessagesCircleIconButton
import com.graphium.messages.ui.components.MessagesGradientBackground
import com.graphium.messages.ui.components.MessagesSearchPill
import com.graphium.messages.ui.components.MessagesSectionHeader
import com.graphium.messages.ui.components.MessagesSwitch
import com.graphium.messages.ui.components.formatConversationTimestamp
import com.graphium.messages.ui.components.segmentedCardShape
import com.graphium.messages.ui.theme.GraphiumMessagesTheme
import com.graphium.messages.ui.theme.MessagesPrefs
import com.graphium.messages.viewmodel.MainViewModel
import com.graphium.messages.viewmodel.ViewModelFactory

class MainActivity : ComponentActivity() {

    private lateinit var viewModel: MainViewModel

    private var conversationsState by mutableStateOf<List<Conversation>>(emptyList())
    private var allConversationsState by mutableStateOf<List<Conversation>>(emptyList())
    private var isLoadingState by mutableStateOf(true)
    private var searchQueryState by mutableStateOf("")
    private var activeCategoryState by mutableStateOf("All")
    private var selectedThreadIds by mutableStateOf<Set<Long>>(emptySet())

    private var themeModeState by mutableStateOf(MessagesPrefs.MessagesThemeMode.SYSTEM)
    private var dynamicColorState by mutableStateOf(true)
    private var hideNotifTextState by mutableStateOf(false)
    private var autoCopyCodesState by mutableStateOf(false)

    private var showDefaultSmsDialog by mutableStateOf(false)
    private var showSettingsSheet by mutableStateOf(false)
    private var showDeleteConfirm by mutableStateOf(false)

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        if (permissions.values.all { it }) {
            viewModel.loadConversations()
            checkDefaultSmsApp()
        } else {
            Toast.makeText(this, "Permissions required for SMS app", Toast.LENGTH_SHORT).show()
            isLoadingState = false
        }
    }

    private val defaultSmsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        syncPrefs()

        val repository = SmsRepository(this)
        viewModel = ViewModelProvider(this, ViewModelFactory(repository))[MainViewModel::class.java]
        viewModel.initScheduledRepo(this)

        viewModel.filteredConversations.observe(this) { list ->
            conversationsState = list
            val valid = list.map { it.threadId }.toSet()
            selectedThreadIds = selectedThreadIds.intersect(valid)
        }
        viewModel.conversations.observe(this) { list ->
            allConversationsState = list
        }
        viewModel.isLoading.observe(this) { loading ->
            isLoadingState = loading
        }

        viewModel.registerObserver(this)
        checkPermissions()

        setContent {
            GraphiumMessagesTheme(
                themeMode = themeModeState,
                dynamicColor = dynamicColorState,
            ) {
                MessagesGradientBackground {
                    MessagesInboxScreen()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        syncPrefs()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS)
            == PackageManager.PERMISSION_GRANTED
        ) {
            viewModel.loadConversations()
        } else {
            isLoadingState = false
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        viewModel.unregisterObserver(this)
    }

    private fun syncPrefs() {
        themeModeState = MessagesPrefs.getThemeMode(this)
        dynamicColorState = MessagesPrefs.isDynamicColor(this)
        hideNotifTextState = SmsReceiver.hidesNotificationText(this)
        autoCopyCodesState = SmsReceiver.autoCopiesCodes(this)
    }

    private fun checkPermissions() {
        val permissions = mutableListOf(
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_CONTACTS,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            viewModel.loadConversations()
        } else {
            requestPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun checkDefaultSmsApp() {
        if (Telephony.Sms.getDefaultSmsPackage(this) != packageName) {
            showDefaultSmsDialog = true
        }
    }

    private fun launchDefaultSmsPicker() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager?.isRoleAvailable(RoleManager.ROLE_SMS) == true) {
                defaultSmsLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS))
                return
            }
        }
        runCatching {
            val intent = Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
            intent.putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, packageName)
            startActivity(intent)
        }
    }

    private fun openConversation(conversation: Conversation, showSchedule: Boolean = false) {
        val intent = Intent(this, ConversationActivity::class.java).apply {
            putExtra("thread_id", conversation.threadId)
            putExtra("address", conversation.address)
            putExtra("contact_name", conversation.contactName)
            if (showSchedule) putExtra("EXTRA_SHOW_SCHEDULE", true)
        }
        startActivity(intent)
    }

    @Composable
    private fun MessagesInboxScreen() {
        val selecting = selectedThreadIds.isNotEmpty()
        BackHandler(enabled = selecting) { selectedThreadIds = emptySet() }

        val unreadCount = remember(allConversationsState) {
            allConversationsState.count { !it.read && !it.isArchived }
        }
        val categories = remember {
            listOf("All", "Unread", "OTP", "Transactions", "Bills", "Archived")
        }

        val selectedItems = remember(conversationsState, selectedThreadIds) {
            conversationsState.filter { it.threadId in selectedThreadIds }
        }
        val allPinned = selectedItems.isNotEmpty() && selectedItems.all { it.isPinned }
        val allArchived = selectedItems.isNotEmpty() && selectedItems.all { it.isArchived }

        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                AnimatedContent(
                    targetState = selecting,
                    label = "messagesHeaderMode",
                ) { isSelecting ->
                    if (isSelecting) {
                        SelectionTopBar(
                            count = selectedThreadIds.size,
                            allSelected = conversationsState.isNotEmpty() &&
                                selectedThreadIds.size == conversationsState.size,
                            onClose = { selectedThreadIds = emptySet() },
                            onToggleSelectAll = {
                                selectedThreadIds = if (selectedThreadIds.size == conversationsState.size) {
                                    emptySet()
                                } else {
                                    conversationsState.map { it.threadId }.toSet()
                                }
                            },
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                        ) {
                                            Text(
                                                text = "Graphium",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            )
                                        }
                                        if (unreadCount > 0) {
                                            Surface(
                                                shape = RoundedCornerShape(50),
                                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                            ) {
                                                Text(
                                                    text = "$unreadCount unread",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "Messages",
                                        style = MaterialTheme.typography.headlineLarge,
                                        color = MaterialTheme.colorScheme.onBackground,
                                    )
                                }

                                MessagesCircleIconButton(
                                    icon = Icons.Rounded.ScheduleSend,
                                    contentDescription = "Scheduled messages",
                                    onClick = {
                                        startActivity(Intent(this@MainActivity, ScheduledMessagesActivity::class.java))
                                    },
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                MessagesCircleIconButton(
                                    icon = Icons.Rounded.Settings,
                                    contentDescription = "Preferences",
                                    onClick = { showSettingsSheet = true },
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            MessagesSearchPill(
                                query = searchQueryState,
                                onQueryChange = { q ->
                                    searchQueryState = q
                                    viewModel.setSearchQuery(q)
                                },
                                placeholder = getString(R.string.search_messages),
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                categories.forEach { cat ->
                                    val selected = activeCategoryState == cat
                                    Surface(
                                        onClick = {
                                            activeCategoryState = cat
                                            viewModel.setFilterCategory(cat)
                                        },
                                        shape = RoundedCornerShape(50),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            if (cat == "Unread" && unreadCount > 0) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(7.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.primary),
                                                )
                                            }
                                            Text(
                                                text = cat,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (isLoadingState && conversationsState.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                } else if (conversationsState.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(28.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 18.dp),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 28.dp, vertical = 40.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Chat,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(28.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.height(14.dp))
                                Text(
                                    text = if (searchQueryState.isNotBlank()) {
                                        "No matching messages"
                                    } else if (activeCategoryState == "All") {
                                        "No conversations yet"
                                    } else {
                                        "No $activeCategoryState messages"
                                    },
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Start a new chat or switch category filters above.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = 128.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        itemsIndexed(
                            items = conversationsState,
                            key = { idx, c -> "${c.threadId}_${c.address}_$idx" },
                        ) { idx, conv ->
                            val isSelected = conv.threadId in selectedThreadIds
                            ConversationRowCard(
                                conversation = conv,
                                shape = segmentedCardShape(idx, conversationsState.size),
                                selected = isSelected,
                                onClick = {
                                    if (selecting) {
                                        selectedThreadIds = if (isSelected) {
                                            selectedThreadIds - conv.threadId
                                        } else {
                                            selectedThreadIds + conv.threadId
                                        }
                                    } else {
                                        openConversation(conv)
                                    }
                                },
                                onLongClick = {
                                    selectedThreadIds = if (isSelected) {
                                        selectedThreadIds - conv.threadId
                                    } else {
                                        selectedThreadIds + conv.threadId
                                    }
                                },
                                onCopyOtp = { code ->
                                    SmsReceiver.copyCode(this@MainActivity, code)
                                    Toast.makeText(this@MainActivity, R.string.code_copied, Toast.LENGTH_SHORT).show()
                                },
                            )
                        }
                    }
                }
            }

            // Floating multi-select action pill bar
            AnimatedVisibility(
                visible = selecting,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    tonalElevation = 10.dp,
                    shadowElevation = 12.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SelectionActionPill(
                            icon = Icons.Rounded.Schedule,
                            label = "Schedule",
                            onClick = {
                                val first = selectedItems.firstOrNull()
                                selectedThreadIds = emptySet()
                                if (first != null) openConversation(first, showSchedule = true)
                            },
                        )
                        SelectionActionPill(
                            icon = Icons.Rounded.PushPin,
                            label = if (allPinned) "Unpin" else "Pin",
                            onClick = {
                                selectedItems.forEach {
                                    if (allPinned) viewModel.unpinConversation(it.threadId)
                                    else viewModel.pinConversation(it.threadId)
                                }
                                selectedThreadIds = emptySet()
                            },
                        )
                        SelectionActionPill(
                            icon = if (allArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                            label = if (allArchived) "Restore" else "Archive",
                            onClick = {
                                selectedItems.forEach {
                                    if (allArchived) viewModel.unarchiveConversation(it.threadId)
                                    else viewModel.archiveConversation(it.threadId)
                                }
                                selectedThreadIds = emptySet()
                            },
                        )
                        SelectionActionPill(
                            icon = Icons.Rounded.MarkChatRead,
                            label = "Read",
                            onClick = {
                                selectedItems.forEach { viewModel.markAsRead(it.threadId) }
                                selectedThreadIds = emptySet()
                            },
                        )
                        SelectionActionPill(
                            icon = Icons.Rounded.DeleteOutline,
                            label = "Delete",
                            tint = MaterialTheme.colorScheme.error,
                            onClick = { showDeleteConfirm = true },
                        )
                    }
                }
            }

            // Start chat FAB
            AnimatedVisibility(
                visible = !selecting,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 20.dp, bottom = 22.dp),
            ) {
                ExtendedFloatingActionButton(
                    onClick = { startActivity(Intent(this@MainActivity, ComposeSmsActivity::class.java)) },
                    icon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                    text = { Text(getString(R.string.start_chat)) },
                    shape = RoundedCornerShape(22.dp),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }

        if (showSettingsSheet) {
            MessagesPreferencesSheet(
                themeMode = themeModeState,
                dynamicColor = dynamicColorState,
                hideNotifText = hideNotifTextState,
                autoCopyCodes = autoCopyCodesState,
                onDismiss = { showSettingsSheet = false },
                onThemeModeChange = { mode ->
                    themeModeState = mode
                    MessagesPrefs.setThemeMode(this, mode)
                },
                onDynamicColorChange = { enabled ->
                    dynamicColorState = enabled
                    MessagesPrefs.setDynamicColor(this, enabled)
                },
                onHideNotifTextChange = { hide ->
                    hideNotifTextState = hide
                    SmsReceiver.setHidesNotificationText(this, hide)
                },
                onAutoCopyCodesChange = { enabled ->
                    autoCopyCodesState = enabled
                    SmsReceiver.setAutoCopiesCodes(this, enabled)
                },
                onOpenScheduled = {
                    showSettingsSheet = false
                    startActivity(Intent(this, ScheduledMessagesActivity::class.java))
                },
                onScheduleNew = {
                    showSettingsSheet = false
                    startActivity(
                        Intent(this, ComposeSmsActivity::class.java).apply {
                            putExtra("EXTRA_SHOW_SCHEDULE", true)
                        },
                    )
                },
            )
        }

        if (showDeleteConfirm) {
            val count = selectedThreadIds.size
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                shape = RoundedCornerShape(28.dp),
                title = { Text("Delete $count conversation${if (count == 1) "" else "s"}?") },
                text = { Text("This permanently deletes the selected conversation history.") },
                confirmButton = {
                    Button(
                        onClick = {
                            val ids = selectedThreadIds.toList()
                            showDeleteConfirm = false
                            selectedThreadIds = emptySet()
                            viewModel.deleteConversations(ids)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        shape = RoundedCornerShape(50),
                    ) { Text("Delete") }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
                },
            )
        }

        if (showDefaultSmsDialog) {
            AlertDialog(
                onDismissRequest = { showDefaultSmsDialog = false },
                shape = RoundedCornerShape(28.dp),
                title = { Text("Set default SMS app") },
                text = {
                    Text("To send and delete messages, ${getString(R.string.app_name)} needs to be your default messaging app.")
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showDefaultSmsDialog = false
                            launchDefaultSmsPicker()
                        },
                        shape = RoundedCornerShape(50),
                    ) { Text("Set as default") }
                },
                dismissButton = {
                    TextButton(onClick = { showDefaultSmsDialog = false }) { Text("Not now") }
                },
            )
        }
    }
}

@Composable
private fun SelectionTopBar(
    count: Int,
    allSelected: Boolean,
    onClose: () -> Unit,
    onToggleSelectAll: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MessagesCircleIconButton(
                icon = Icons.Rounded.Close,
                contentDescription = "Cancel selection",
                onClick = onClose,
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = "$count selected",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            FilledTonalButton(
                onClick = onToggleSelectAll,
                shape = RoundedCornerShape(50),
            ) {
                Icon(Icons.Rounded.SelectAll, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (allSelected) "None" else "All")
            }
        }
    }
}

@Composable
private fun SelectionActionPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.height(2.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = tint)
    }
}

@Composable
private fun ConversationRowCard(
    conversation: Conversation,
    shape: androidx.compose.ui.graphics.Shape,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCopyOtp: (String) -> Unit,
) {
    val displayName = conversation.contactName?.takeIf { it.isNotBlank() && it != "Unknown" } ?: conversation.address
    val isUnread = !conversation.read
    val detectedOtp = remember(conversation.snippet) { OtpDetector.find(conversation.snippet) }

    val cardColor by animateColorAsState(
        targetValue = when {
            selected -> MaterialTheme.colorScheme.secondaryContainer
            isUnread -> MaterialTheme.colorScheme.surfaceContainerHighest
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = spring(stiffness = 450f),
        label = "convCardBg",
    )

    Surface(
        shape = shape,
        color = cardColor,
        border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MessageAvatar(
                label = displayName,
                size = 48.dp,
                fontSize = 18.sp,
                selected = selected,
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = if (isUnread) FontWeight.Bold else FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    if (conversation.isPinned) {
                        Icon(
                            imageVector = Icons.Rounded.PushPin,
                            contentDescription = "Pinned",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    Text(
                        text = formatConversationTimestamp(conversation.date),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUnread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(modifier = Modifier.height(3.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = conversation.snippet,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (isUnread) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (isUnread) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (isUnread) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                }

                if (detectedOtp != null && !selected) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        onClick = { onCopyOtp(detectedOtp) },
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Copy $detectedOtp",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessagesPreferencesSheet(
    themeMode: MessagesPrefs.MessagesThemeMode,
    dynamicColor: Boolean,
    hideNotifText: Boolean,
    autoCopyCodes: Boolean,
    onDismiss: () -> Unit,
    onThemeModeChange: (MessagesPrefs.MessagesThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onHideNotifTextChange: (Boolean) -> Unit,
    onAutoCopyCodesChange: (Boolean) -> Unit,
    onOpenScheduled: () -> Unit,
    onScheduleNew: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = "Messages settings",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 8.dp),
            )

            MessagesSectionHeader("Privacy & verification")
            Surface(
                onClick = { onHideNotifTextChange(!hideNotifText) },
                shape = segmentedCardShape(0, 2, outer = 22.dp, inner = 6.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.NotificationsOff, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Hide message text in notifications", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text("Show sender only in the notification shade", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    MessagesSwitch(checked = hideNotifText, onCheckedChange = onHideNotifTextChange)
                }
            }
            Surface(
                onClick = { onAutoCopyCodesChange(!autoCopyCodes) },
                shape = segmentedCardShape(1, 2, outer = 22.dp, inner = 6.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Password, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-copy verification codes", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text("Put incoming OTPs on the clipboard automatically", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    MessagesSwitch(checked = autoCopyCodes, onCheckedChange = onAutoCopyCodesChange)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            MessagesSectionHeader("Scheduling")
            Surface(
                onClick = onOpenScheduled,
                shape = segmentedCardShape(0, 2, outer = 22.dp, inner = 6.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.ScheduleSend, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(14.dp))
                    Text("Scheduled messages", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
            Surface(
                onClick = onScheduleNew,
                shape = segmentedCardShape(1, 2, outer = 22.dp, inner = 6.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(14.dp))
                    Text("Schedule a new message", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            MessagesSectionHeader("Appearance")
            val themeCount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 2 else 1
            Surface(
                shape = segmentedCardShape(0, themeCount, outer = 22.dp, inner = 6.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Contrast, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Theme", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        MessagesPrefs.MessagesThemeMode.entries.forEach { mode ->
                            val active = mode == themeMode
                            Surface(
                                onClick = { onThemeModeChange(mode) },
                                shape = RoundedCornerShape(50),
                                color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                            ) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Surface(
                    onClick = { onDynamicColorChange(!dynamicColor) },
                    shape = segmentedCardShape(1, 2, outer = 22.dp, inner = 6.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(14.dp))
                        Text("Dynamic wallpaper color", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                        MessagesSwitch(checked = dynamicColor, onCheckedChange = onDynamicColorChange)
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}
