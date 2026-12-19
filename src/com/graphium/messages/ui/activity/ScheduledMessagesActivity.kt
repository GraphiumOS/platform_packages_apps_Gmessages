package com.graphium.messages.ui.activity

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ScheduleSend
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.graphium.messages.R
import com.graphium.messages.data.model.Message
import com.graphium.messages.data.repository.ScheduledMessageRepository
import com.graphium.messages.data.repository.SmsRepository
import com.graphium.messages.ui.components.MessageAvatar
import com.graphium.messages.ui.components.MessagesCircleIconButton
import com.graphium.messages.ui.components.MessagesGradientBackground
import com.graphium.messages.ui.components.segmentedCardShape
import com.graphium.messages.ui.theme.GraphiumMessagesTheme
import com.graphium.messages.ui.theme.MessagesPrefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ScheduledMessagesActivity : ComponentActivity() {

    private lateinit var repository: ScheduledMessageRepository
    private var scheduledList by mutableStateOf<List<Message>>(emptyList())
    private var deletingMessage by mutableStateOf<Message?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        repository = ScheduledMessageRepository(this)
        loadScheduled()

        setContent {
            GraphiumMessagesTheme(
                themeMode = MessagesPrefs.getThemeMode(this),
                dynamicColor = MessagesPrefs.isDynamicColor(this),
            ) {
                MessagesGradientBackground {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MessagesCircleIconButton(
                                icon = Icons.Rounded.ArrowBack,
                                contentDescription = "Back",
                                onClick = { finish() },
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = getString(R.string.action_scheduled_messages),
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onBackground,
                                )
                                Text(
                                    text = "${scheduledList.size} queued",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        if (scheduledList.isEmpty()) {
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
                                                .background(MaterialTheme.colorScheme.tertiaryContainer),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ScheduleSend,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.size(30.dp),
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(14.dp))
                                        Text(
                                            text = "No scheduled messages",
                                            style = MaterialTheme.typography.titleLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "Tap the clock icon inside any chat to schedule a message for later.",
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
                                    .fillMaxWidth()
                                    .navigationBarsPadding(),
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                itemsIndexed(
                                    items = scheduledList,
                                    key = { _, m -> m.id },
                                ) { idx, msg ->
                                    val displayName = msg.contactName?.takeIf { it.isNotBlank() && it != "Unknown" } ?: msg.address
                                    val dateStr = SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault()).format(Date(msg.date))
                                    Surface(
                                        onClick = { deletingMessage = msg },
                                        shape = segmentedCardShape(idx, scheduledList.size),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 14.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            MessageAvatar(
                                                label = displayName,
                                                size = 44.dp,
                                                fontSize = 17.sp,
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = displayName,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = msg.body,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Spacer(modifier = Modifier.height(6.dp))
                                                Surface(
                                                    shape = RoundedCornerShape(50),
                                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                                ) {
                                                    Text(
                                                        text = dateStr,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                                    )
                                                }
                                            }
                                            IconButton(onClick = { deletingMessage = msg }) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Delete scheduled message",
                                                    tint = MaterialTheme.colorScheme.error,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    deletingMessage?.let { msg ->
                        AlertDialog(
                            onDismissRequest = { deletingMessage = null },
                            shape = RoundedCornerShape(28.dp),
                            title = { Text("Delete scheduled message?") },
                            text = { Text("Cancel sending \"${msg.body}\" to ${msg.contactName ?: msg.address}?") },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        deletingMessage = null
                                        repository.removeScheduledMessage(msg.id)
                                        loadScheduled()
                                        Toast.makeText(
                                            this@ScheduledMessagesActivity,
                                            "Scheduled message deleted",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError,
                                    ),
                                    shape = RoundedCornerShape(50),
                                ) { Text("Delete") }
                            },
                            dismissButton = {
                                TextButton(onClick = { deletingMessage = null }) { Text("Cancel") }
                            },
                        )
                    }
                }
            }
        }
    }

    private fun loadScheduled() {
        val smsRepo = SmsRepository(this)
        scheduledList = repository.getScheduledMessages().map { msg ->
            val currentName = msg.contactName?.takeIf { it != "Unknown" }
            if (currentName == null || currentName == msg.address) {
                val name = smsRepo.getContactName(msg.address)
                if (name != null) msg.copy(contactName = name) else msg.copy(contactName = currentName)
            } else {
                msg.copy(contactName = currentName)
            }
        }.sortedBy { it.date }
    }
}
