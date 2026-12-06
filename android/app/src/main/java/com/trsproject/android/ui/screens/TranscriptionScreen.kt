package com.trsproject.android.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.widget.Toast
import android.content.pm.PackageManager
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.trsproject.android.network.CallEvent
import com.trsproject.android.network.CallService
import com.trsproject.android.network.MicStreamStatus
import com.trsproject.android.network.MicUnavailableException
import com.trsproject.android.network.streamMicrophoneToCall
import com.trsproject.android.ui.theme.TRSProjectTheme
import androidx.compose.ui.unit.sp
import com.trsproject.android.data.model.CaptionPreferences
import com.trsproject.android.data.remote.SupabaseService
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Data model for a caption line
data class CaptionMessage(
    val id: Int,
    val senderName: String,
    val text: String,
    val isMe: Boolean,
    /** True if this was our caption and it couldn't be sent (captions socket was down). */
    val failed: Boolean = false,
    /** False while the text is still interim; later messages with the same id replace it. */
    val isFinal: Boolean = true
)

/**
 * Adds [msg] to [captions]. A message whose id is already shown for the same side replaces that
 * bubble: interim text being refined, or the server echoing back a caption we sent.
 */
internal fun mergeCaption(captions: List<CaptionMessage>, msg: CaptionMessage): List<CaptionMessage> {
    val index = captions.indexOfFirst { it.isMe == msg.isMe && it.id == msg.id }
    return when {
        index < 0 -> captions + msg
        // A late interim update must not overwrite the finished text
        captions[index].isFinal && !msg.isFinal -> captions
        else -> captions.toMutableList().also { it[index] = msg }
    }
}

fun saveTranscriptionToFile(context: android.content.Context, contactName: String, captions: List<CaptionMessage>) {
    try {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val safeName = contactName.replace(Regex("[^a-zA-Z0-9.-]"), "_")
        val fileName = "Transcription_${safeName}_$timestamp.txt"
        val directory = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
        
        if (directory != null) {
            if (!directory.exists()) {
                directory.mkdirs()
            }
            val file = File(directory, fileName)
            file.printWriter().use { out ->
                out.println("Call Transcription with $contactName")
                out.println("Date: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())}")
                out.println("--------------------------------------------------")
                for (caption in captions) {
                    out.println("${caption.senderName}: ${caption.text}")
                }
            }
            android.util.Log.d("TranscriptionScreen", "Transcription saved to ${file.absolutePath}")
        }
    } catch (e: Exception) {
        android.util.Log.e("TranscriptionScreen", "Failed to save transcription: ${e.message}")
    }
}

@Composable
fun TranscriptionScreen(
    modifier: Modifier = Modifier,
    contactName: String? = null,
    contactPhoneNumber: String? = null,
    /** Twilio CallSid of the already-connected call (placed by OutgoingCallScreen or accepted on IncomingCallScreen). */
    callSid: String? = null,
    callEvents: Flow<CallEvent> = emptyFlow(),
    initialCaptionPreferences: CaptionPreferences? = null,
    callService: CallService = remember { CallService() },
    /** Called once the call ends (either side hung up), while the "Call Ended" view is shown. */
    onCallEnded: () -> Unit = {},
    onBack: () -> Unit = {}
) {
    var captionPreferences by remember { mutableStateOf(initialCaptionPreferences ?: CaptionPreferences()) }
    var autoCaptionApplied by remember { mutableStateOf(false) }

    val context = LocalContext.current
    var visibleCaptions by remember { mutableStateOf(listOf<CaptionMessage>()) }
    
    // Prefer the contact name, then the phone number; never show a placeholder like "null"
    val displayName = contactName?.takeIf { it.isNotBlank() && it != "null" }
        ?: contactPhoneNumber?.takeIf { it.isNotBlank() }
        ?: "Caller"

    LaunchedEffect(Unit) {
        if (initialCaptionPreferences == null) {
            try {
                val userId = SupabaseService.client.auth.currentUserOrNull()?.id
                if (userId != null) {
                    val prefs = SupabaseService.fetchCaptionPreferences(userId)
                    captionPreferences = prefs
                }
            } catch (e: Exception) {
                android.util.Log.w("TranscriptionScreen", "Failed to fetch caption preferences: ${e.message}")
            }
        }
    }

    var onCall by remember { mutableStateOf(true) }
    var hasSavedTranscription by remember { mutableStateOf(false) }

    LaunchedEffect(onCall) {
        if (!onCall) {
            onCallEnded()
            if (!hasSavedTranscription && visibleCaptions.isNotEmpty()) {
                saveTranscriptionToFile(context, displayName, visibleCaptions)
                hasSavedTranscription = true
            }
        }
    }
    var isMuted by remember { mutableStateOf(false) }

    LaunchedEffect(captionPreferences.autoCaptionEnabled) {
        if (!autoCaptionApplied) {
            isMuted = !captionPreferences.autoCaptionEnabled
            autoCaptionApplied = true
        }
    }
    var isSpeakerOn by remember { mutableStateOf(false) }
    var isEditingSpeech by remember { mutableStateOf(false) }
    var inputText by remember { mutableStateOf("") }

    var twilioStatus by remember { mutableStateOf<String?>("Connected") }
    var isEndingCall by remember { mutableStateOf(false) }
    var endCallError by remember { mutableStateOf<String?>(null) }

    val coroutineScope = rememberCoroutineScope()

    val listState = rememberLazyListState()
    var webSocket by remember { mutableStateOf<okhttp3.WebSocket?>(null) }
    var captionsConnected by remember { mutableStateOf(true) }

    fun captionPayload(caption: CaptionMessage): String = org.json.JSONObject().apply {
        put("id", caption.id)
        put("senderName", caption.senderName)
        put("text", caption.text)
        put("isMe", true)
    }.toString()

    /** Shows the user's own caption and sends it to the other party; marks it failed if the socket is down. */
    fun sendMyCaption(text: String) {
        val caption = CaptionMessage(
            id = System.currentTimeMillis().toInt(),
            senderName = "Me",
            text = text,
            isMe = true
        )
        val sent = webSocket?.send(captionPayload(caption)) == true
        visibleCaptions = visibleCaptions + caption.copy(failed = !sent)
    }

    fun retryCaption(caption: CaptionMessage) {
        val sent = webSocket?.send(captionPayload(caption)) == true
        if (sent) {
            visibleCaptions = visibleCaptions.map { if (it.id == caption.id) it.copy(failed = false) else it }
        }
    }

    fun hangUp(sid: String) {
        isEndingCall = true
        endCallError = null
        coroutineScope.launch {
            val result = callService.endCall(sid)
            if (!result.success) {
                android.util.Log.e("TranscriptionScreen", "endCall failed: ${result.errorMessage}")
                endCallError = result.errorMessage ?: "Unknown error"
            }
            isEndingCall = false
        }
    }

    fun handleEndCall() {
        android.util.Log.d("TranscriptionScreen", "handleEndCall triggered. callSid=$callSid")
        onCall = false
        twilioStatus = "Call Ended"
        val sid = callSid ?: return
        hangUp(sid)
    }

    // The other party hung up
    LaunchedEffect(callSid) {
        if (callSid == null) return@LaunchedEffect
        callEvents.collect { event ->
            if (event.callSid == callSid && event.isTerminal && onCall) {
                onCall = false
                twilioStatus = when (event.status) {
                    "failed" -> "The call dropped due to a connection problem"
                    "busy", "no-answer", "canceled" -> "The call was disconnected"
                    else -> "$displayName hung up"
                }
            }
        }
    }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    // After a second denial Android stops showing the prompt, so send the user to app settings
    var micPermissionDenials by remember { mutableStateOf(0) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasMicPermission = isGranted
        if (!isGranted) micPermissionDenials++
    }

    fun requestMicPermission() {
        val grantedNow = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        when {
            grantedNow -> hasMicPermission = true
            micPermissionDenials >= 2 -> context.startActivity(
                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = android.net.Uri.fromParts("package", context.packageName, null)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            else -> permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Set when the mic can't be used; "Retry mic" clears it, restarting the stream
    var micError by remember { mutableStateOf<String?>(null) }
    val micUnusable = !hasMicPermission || micError != null

    // If the other party can't hear the user, open the typing box so they can still communicate
    LaunchedEffect(micUnusable, onCall) {
        if (micUnusable && onCall) isEditingSpeech = true
    }

    LaunchedEffect(Unit) {
        if (!hasMicPermission) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    var micStatusText by remember { mutableStateOf("Mic: Connecting…") }

    // Streams the mic into the call so the other party hears the user. The server captions this
    // audio (it's the call's outbound track), so the user's own speech still shows up below.
    LaunchedEffect(onCall, isMuted, hasMicPermission, micError, callSid) {
        if (!onCall || isMuted || micUnusable || callSid == null) {
            micStatusText = when {
                isMuted -> "Mic: Muted"
                !hasMicPermission -> "Mic: No permission"
                micError != null -> "Mic: Stopped"
                else -> "Mic: Disabled"
            }
            return@LaunchedEffect
        }
        try {
            streamMicrophoneToCall(callService, callSid) { status ->
                micStatusText = when (status) {
                    MicStreamStatus.CONNECTING -> "Mic: Connecting…"
                    MicStreamStatus.STREAMING -> "Mic: Live"
                    MicStreamStatus.RECONNECTING -> "Mic: Reconnecting…"
                }
            }
        } catch (e: MicUnavailableException) {
            android.util.Log.e("TranscriptionScreen", "Mic stream stopped: ${e.message}")
            micError = e.message
        }
    }

    // WebSocket for live dual-sided transcription while the call is active. Reconnects with
    // backoff if it drops, and shows a banner while captions are disconnected.
    LaunchedEffect(onCall, displayName) {
        if (!onCall) return@LaunchedEffect
        var attempt = 0
        while (true) {
            val dropped = kotlinx.coroutines.CompletableDeferred<Throwable?>()
            val socket = callService.connectTranscriptionWebSocket(
                contactName = displayName,
                onConnected = {
                    coroutineScope.launch {
                        attempt = 0
                        captionsConnected = true
                    }
                },
                onDisconnected = { dropped.complete(it) }
            ) { msg ->
                coroutineScope.launch {
                    // The server labels the other party generically; use the name we know
                    val labeled = if (msg.isMe) msg else msg.copy(senderName = displayName)
                    visibleCaptions = mergeCaption(visibleCaptions, labeled)
                }
            }
            webSocket = socket
            try {
                val cause = dropped.await()
                android.util.Log.w("TranscriptionScreen", "Captions socket dropped: ${cause?.message}")
            } finally {
                socket.close(1000, "Call Ended")
                webSocket = null
            }
            captionsConnected = false
            attempt++
            kotlinx.coroutines.delay(minOf(1000L shl minOf(attempt - 1, 4), 10_000L))
        }
    }

    // Auto-scroll to the newest message when it appears (animated), and keep the bottom in view
    // as interim text grows the last bubble (instant, so rapid updates don't queue animations)
    var lastScrolledSize by remember { mutableStateOf(0) }
    LaunchedEffect(visibleCaptions.size, visibleCaptions.lastOrNull()?.text) {
        if (visibleCaptions.isEmpty()) return@LaunchedEffect
        val lastIndex = visibleCaptions.size - 1
        if (visibleCaptions.size != lastScrolledSize) {
            lastScrolledSize = visibleCaptions.size
            listState.animateScrollToItem(lastIndex)
        } else {
            // Large offset scrolls to the bottom of the last item rather than its top
            listState.scrollToItem(lastIndex, scrollOffset = Int.MAX_VALUE / 2)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Header
        Text(
            text = if (onCall) displayName else "No Active Call",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        Text(
            text = if (onCall) "Active Call - Live Captioning" else "Call Ended",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (onCall) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = if (isMuted) "Mic: Muted" else micStatusText,
                style = MaterialTheme.typography.labelSmall,
                color = if (isMuted) Color.Red else MaterialTheme.colorScheme.secondary,
                fontWeight = FontWeight.Medium
            )
        }

        if (onCall && twilioStatus != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = twilioStatus!!,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (!onCall) {
            // Automatically save transcript locally when call ends
            LaunchedEffect(Unit) {
                if (visibleCaptions.isNotEmpty()) {
                    try {
                        val transcriptText = visibleCaptions.joinToString("\n") { "[${it.senderName}]: ${it.text}" }
                        val sid = callSid ?: "local_${System.currentTimeMillis()}"
                        val file = java.io.File(context.filesDir, "transcript_$sid.txt")
                        file.writeText(transcriptText)
                    } catch (e: Exception) {
                        android.util.Log.e("TranscriptionScreen", "Failed to save local transcript", e)
                    }
                }
            }

            // Screen shown when call ends
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = twilioStatus ?: "Call Ended",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Transcript saved securely on your device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                endCallError?.let { error ->
                    Spacer(modifier = Modifier.height(16.dp))
                    StatusBanner(
                        message = "Couldn't hang up the call, so the other person may still be connected. ($error)",
                        actionLabel = "Try again",
                        onAction = { callSid?.let { hangUp(it) } }
                    )
                }
                Spacer(modifier = Modifier.height(24.dp))
                // Wait for the hang-up request to finish so leaving the screen doesn't cancel it
                Button(onClick = onBack, enabled = !isEndingCall, modifier = Modifier.fillMaxWidth()) {
                    Text(if (isEndingCall) "Ending call…" else "Back to Call History / Home")
                }
            }
        } else {
            // Problems that affect captioning, most important first
            when {
                !hasMicPermission -> StatusBanner(
                    message = "Microphone access is off, so the other person can't hear you. You can type messages below instead.",
                    actionLabel = if (micPermissionDenials >= 2) "Open settings" else "Allow mic",
                    onAction = { requestMicPermission() }
                )
                micError != null -> StatusBanner(
                    message = "$micError The other person can't hear you; type messages below instead.",
                    actionLabel = "Retry mic",
                    onAction = { micError = null }
                )
            }
            if (!captionsConnected) {
                Spacer(modifier = Modifier.height(8.dp))
                StatusBanner(message = "Captions disconnected. Reconnecting…")
            }
            // Active Chat Transcriptions
            if (visibleCaptions.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Call connected. Waiting for speech...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(visibleCaptions) { caption ->
                        CaptionBubble(
                            caption = caption,
                            preferences = captionPreferences,
                            onRetry = { retryCaption(caption) }
                        )
                    }
                }
            }

            if (isEditingSpeech) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.material3.OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Type speech to send...") },
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    IconButton(
                        onClick = {
                            if (inputText.isNotBlank()) {
                                sendMyCaption(inputText.trim())
                                inputText = ""
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Send Speech",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // In-Call Action Control Bar (Mute, Speaker, End Call, Edit, Dial)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 1. Mute / Unmute Button
                CallActionButton(
                    icon = if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                    label = if (isMuted) "Unmute" else "Mute",
                    isActive = isMuted,
                    onClick = { isMuted = !isMuted }
                )

                // 2. Speaker Button
                CallActionButton(
                    icon = Icons.Default.VolumeUp,
                    label = "Speaker",
                    isActive = isSpeakerOn,
                    onClick = { isSpeakerOn = !isSpeakerOn }
                )

                // 3. End Call Button (Red Circle)
                IconButton(
                    onClick = { handleEndCall() },
                    modifier = Modifier
                        .size(56.dp)
                        .background(Color.Red, shape = CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Default.CallEnd,
                        contentDescription = "End Call",
                        tint = Color.White
                    )
                }

                // 4. Edit Speech Button
                CallActionButton(
                    icon = Icons.Default.Edit,
                    label = "Edit Speech",
                    isActive = isEditingSpeech,
                    onClick = { isEditingSpeech = !isEditingSpeech }
                )

                // 5. Keypad / Dial Button
                CallActionButton(
                    icon = Icons.Default.Dialpad,
                    label = "Keypad",
                    onClick = { /* Add dialpad action here */ }
                )
            }
        }
    }
}

@Composable
fun StatusBanner(
    message: String,
    actionLabel: String? = null,
    onAction: () -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.weight(1f)
        )
        if (actionLabel != null) {
            androidx.compose.material3.TextButton(onClick = onAction) {
                Text(actionLabel, color = MaterialTheme.colorScheme.onErrorContainer, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun CaptionBubble(
    caption: CaptionMessage,
    preferences: CaptionPreferences = CaptionPreferences(),
    onRetry: () -> Unit = {}
) {
    val isMe = caption.isMe
    val textFontSize = when (preferences.fontSize) {
        "Small" -> 14.sp
        "Large" -> 20.sp
        "Extra Large" -> 24.sp
        else -> 16.sp
    }

    val highContrast = preferences.highContrastEnabled

    val customTextColor = when (preferences.textColor) {
        "Yellow" -> Color(0xFFFFEB3B)
        "Green" -> Color(0xFF4CAF50)
        "Cyan" -> Color(0xFF00BCD4)
        "White" -> Color.White
        "Black" -> Color.Black
        else -> null
    }

    val bubbleColor = when {
        highContrast -> MaterialTheme.colorScheme.inverseSurface
        isMe -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    val textColor = when {
        highContrast -> MaterialTheme.colorScheme.inverseOnSurface
        customTextColor != null -> customTextColor
        isMe -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val fontWeight = if (highContrast) FontWeight.Bold else FontWeight.Normal

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMe) Alignment.End else Alignment.Start
    ) {
        Text(
            text = caption.senderName,
            style = MaterialTheme.typography.labelSmall,
            color = if (highContrast) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        )

        Box(
            modifier = Modifier
                .widthIn(max = 280.dp)
                .background(
                    color = bubbleColor,
                    shape = RoundedCornerShape(
                        topStart = 16.dp,
                        topEnd = 16.dp,
                        bottomStart = if (isMe) 16.dp else 4.dp,
                        bottomEnd = if (isMe) 4.dp else 16.dp
                    )
                )
                .padding(12.dp)
        ) {
            Text(
                text = caption.text,
                fontSize = textFontSize,
                lineHeight = textFontSize * 1.3f,
                fontWeight = fontWeight,
                color = if (caption.isFinal) textColor else textColor.copy(alpha = 0.6f)
            )
        }
        if (caption.failed) {
            androidx.compose.material3.TextButton(onClick = onRetry) {
                Text(
                    text = "Not sent · Tap to retry",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

// Custom reusable button component for bottom action bar
@Composable
fun CallActionButton(
    icon: ImageVector,
    label: String,
    isActive: Boolean = false,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        FilledTonalIconButton(
            onClick = onClick,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                contentColor = if (isActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        ) {
            Icon(imageVector = icon, contentDescription = label)
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline
        )
    }
}

@Preview(showBackground = true)
@Composable
fun TranscriptionScreenPreview() {
    TRSProjectTheme {
        TranscriptionScreen()
    }
}