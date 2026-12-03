package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.brain.BrainSnapshot
import com.example.data.AssistantMode
import com.example.data.AuraConfig
import com.example.data.BrainLanguage
import com.example.data.BrainLogEntry
import com.example.data.CharacterEmotion
import com.example.data.ContactCandidate
import com.example.service.VoiceServiceStatus
import com.example.ui.PermissionsSnapshot
import com.example.ui.character.Live3DAnimeCharacter
import com.example.ui.theme.ClayButton
import com.example.ui.theme.ClayCard
import com.example.ui.theme.ClayError
import com.example.ui.theme.ClayPillBadge
import com.example.ui.theme.ClaySuccess
import com.example.ui.theme.ClayWarning
import com.example.ui.theme.LocalClayPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    config: AuraConfig,
    brain: BrainSnapshot,
    serviceStatus: VoiceServiceStatus,
    permissions: PermissionsSnapshot,
    onToggleService: () -> Unit,
    onToggleWakeSleep: () -> Unit,
    onCharacterTap: () -> Unit,
    onSelectLanguage: (BrainLanguage) -> Unit,
    onSubmitCommand: (String) -> Unit,
    onSelectCallCandidate: (ContactCandidate) -> Unit,
    onConfirmPendingCall: (Boolean) -> Unit,
    onClearDraft: () -> Unit,
    onReadDraftAloud: () -> Unit,
    onSendDraftNow: () -> Unit,
    onTestBanglaVoice: () -> Unit,
    onTestEnglishVoice: () -> Unit,
    onOpenTtsSettings: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onNavigateTab: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val character = config.selectedCharacter
    var commandInput by remember { mutableStateOf("") }

    val activeEmotion = when {
        serviceStatus.isListening && brain.mode != AssistantMode.SLEEP && !serviceStatus.isSpeaking ->
            CharacterEmotion.LISTENING
        else -> brain.emotion
    }

    val quickChips = remember(config.wakeName) {
        val wake = config.wakeName.replaceFirstChar { it.uppercase() }
        listOf(
            "Read screen",
            "স্ক্রিন পড়ো",
            "Open WhatsApp",
            "Open Telegram",
            "Search Ali in WhatsApp",
            "Search Ali in Telegram",
            "হোয়াটসঅ্যাপে আলি খুঁজো",
            "Call Ali",
            "Type I will be late",
            "Sent",
            "Clear",
            "Hey $wake"
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("home_screen_list"),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Hero Alive 3D Character Card
        item {
            ClayCard(
                accentGlow = character.accentColor,
                contentPadding = PaddingValues(18.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(24.dp))
                                .background(
                                    Brush.radialGradient(
                                        listOf(
                                            character.softSurfaceColor,
                                            character.accentColor.copy(alpha = 0.08f)
                                        )
                                    )
                                )
                                .clickable { onCharacterTap() }
                                .padding(4.dp)
                                .testTag("live_character_stage"),
                            contentAlignment = Alignment.Center
                        ) {
                            Live3DAnimeCharacter(
                                character = character,
                                emotion = activeEmotion,
                                mouthOpenLevel = serviceStatus.mouthOpenLevel,
                                isSpeaking = serviceStatus.isSpeaking,
                                micLevel = serviceStatus.micLevel,
                                size = 114.dp
                            )
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = config.wakeName.replaceFirstChar { it.uppercase() },
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                val badgeText = when {
                                    serviceStatus.isSpeaking -> "SPEAKING"
                                    serviceStatus.isRunning && brain.mode == AssistantMode.SLEEP -> "SLEEP LISTEN"
                                    serviceStatus.isRunning -> "AWAKE"
                                    else -> "OFFLINE"
                                }
                                ClayPillBadge(
                                    text = badgeText,
                                    accentColor = if (serviceStatus.isRunning) ClaySuccess else character.accentColor
                                )
                            }
                            ClayPillBadge(
                                text = "${activeEmotion.displayLabel} • ${brain.emotionToneLabel}",
                                accentColor = character.accentColor,
                                leadingDot = true
                            )
                            Text(
                                text = "${character.title} • ${config.voiceProfile.displayName} (${serviceStatus.femaleVoiceSummary})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = brain.statusBanner,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Live Mic / Speaking status bar
                    AnimatedVisibility(visible = serviceStatus.isRunning || serviceStatus.isSpeaking) {
                        val animatedLevel by animateFloatAsState(
                            targetValue = if (serviceStatus.isSpeaking) serviceStatus.mouthOpenLevel.coerceIn(0.15f, 1f) else serviceStatus.micLevel.coerceIn(0.06f, 1f),
                            animationSpec = spring(),
                            label = "mic_rms"
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (serviceStatus.isSpeaking) Icons.Rounded.VolumeUp else Icons.Rounded.GraphicEq,
                                    contentDescription = "Microphone or voice status",
                                    tint = character.accentColor,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = when {
                                        serviceStatus.isSpeaking -> "Speaking (${activeEmotion.displayLabel})..."
                                        serviceStatus.lastError != null -> serviceStatus.lastError
                                        serviceStatus.partialTranscript.isNotEmpty() -> "Heard: \"${serviceStatus.partialTranscript}\""
                                        brain.mode == AssistantMode.SLEEP -> "Sleeping • Listening for '${config.wakeName}' (${serviceStatus.activeLocaleTag})"
                                        else -> "Awake • Listening (${serviceStatus.activeLocaleTag})"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (serviceStatus.lastError != null) ClayWarning else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            LinearProgressIndicator(
                                progress = { animatedLevel },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(CircleShape),
                                color = character.accentColor,
                                trackColor = character.accentColor.copy(alpha = 0.18f)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ClayButton(
                            onClick = onToggleService,
                            containerColor = if (serviceStatus.isRunning) ClayError else character.accentColor,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("start_stop_aura_button")
                        ) {
                            Icon(
                                imageVector = if (serviceStatus.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (serviceStatus.isRunning) "Stop Engine" else "Start Engine",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        ClayButton(
                            onClick = onToggleWakeSleep,
                            containerColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .weight(0.95f)
                                .testTag("wake_sleep_toggle_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RecordVoiceOver,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (brain.mode == AssistantMode.SLEEP) "Wake Meo" else "Sleep",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    // Pure Bangla vs Pure English Voice Test Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(character.softSurfaceColor.copy(alpha = 0.8f))
                                .clickable(onClick = onTestBanglaVoice)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("test_bangla_voice_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = character.accentColor, modifier = Modifier.size(18.dp))
                            Text(
                                text = "বাংলা ভয়েস শুনুন",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF231D3A),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f))
                                .clickable(onClick = onTestEnglishVoice)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("test_english_voice_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Hear English Voice",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (!serviceStatus.banglaVoiceAvailable) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(ClayWarning.copy(alpha = 0.14f))
                                .clickable(onClick = onOpenTtsSettings)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = ClayWarning, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Bangla TTS voice pack not installed on device. Tap to install Bengali (Bangladesh) in TTS Settings.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // 2. Local AI Brain Language Selection (Bangla & English)
        item {
            ClayCard(accentGlow = MaterialTheme.colorScheme.primary) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Translate,
                            contentDescription = "Language selection",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = "Local AI Brain Language",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "Replies in pure বাংলা for Bangla, and pure English for English",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BrainLanguage.entries.forEach { lang ->
                            val selected = config.brainLanguage == lang
                            val bg = if (selected) character.accentColor else LocalClayPalette.current.surface
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(bg)
                                    .border(
                                        width = 1.5.dp,
                                        color = if (selected) Color.White else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                        shape = RoundedCornerShape(18.dp)
                                    )
                                    .clickable { onSelectLanguage(lang) }
                                    .padding(vertical = 12.dp, horizontal = 8.dp)
                                    .testTag("lang_chip_${lang.code}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = lang.nativeLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = lang.displayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Setup Readiness Checklist
        item {
            ClayCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Companion Readiness",
                        style = MaterialTheme.typography.titleLarge
                    )
                    ReadinessRow(
                        icon = Icons.Rounded.Mic,
                        title = "Microphone Access",
                        subtitle = if (permissions.hasMic) "Ready • Listens in Sleep mode for '${config.wakeName}'" else "Tap to grant microphone permission",
                        isReady = permissions.hasMic,
                        onClick = onRequestMicPermission,
                        testTag = "readiness_mic"
                    )
                    ReadinessRow(
                        icon = Icons.Rounded.AccessibilityNew,
                        title = "Transparent 3D Overlay & Text Reader",
                        subtitle = if (permissions.isAccessibilityEnabled) {
                            "Connected • Live 3D overlay at ${(config.overlayOpacity * 100).toInt()}%"
                        } else {
                            "Enable Meo in Accessibility Settings"
                        },
                        isReady = permissions.isAccessibilityEnabled,
                        onClick = onOpenAccessibilitySettings,
                        testTag = "readiness_accessibility"
                    )
                    ReadinessRow(
                        icon = Icons.Rounded.Lock,
                        title = "Owner Fingerprint & Voiceprint",
                        subtitle = buildString {
                            append(if (config.isOwnerIdentityVerified) "Fingerprint/Password Saved" else "Verify Fingerprint Once")
                            append(" • ")
                            append(if (config.voiceprint != null) "Voiceprint Enrolled" else "Enroll Voiceprint")
                        },
                        isReady = config.isOwnerIdentityVerified || config.voiceprint != null,
                        onClick = { onNavigateTab(3) },
                        testTag = "readiness_security"
                    )
                    ReadinessRow(
                        icon = Icons.Rounded.Apps,
                        title = "Controlled APKs (${config.controlledApps.size})",
                        subtitle = if (config.controlledApps.isNotEmpty()) {
                            config.controlledApps.take(3).joinToString(", ") { it.displayName }
                        } else {
                            "Import or choose which APKs Meo controls"
                        },
                        isReady = config.controlledApps.isNotEmpty(),
                        onClick = { onNavigateTab(2) },
                        testTag = "readiness_apps"
                    )
                }
            }
        }

        // 3b. Active Step-by-Step Voice Call / Draft Control Card
        if (brain.pendingCallContact != null || brain.callCandidates.isNotEmpty() || brain.isDraftTyped) {
            item {
                ClayCard(accentGlow = character.accentColor) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (brain.pendingCallContact != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.Call, contentDescription = null, tint = ClaySuccess)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Call ${brain.pendingCallContact.displayName}?",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = "${brain.pendingCallContact.phoneNumber} • Say 'Yes' or 'No'",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ClayButton(
                                    onClick = { onConfirmPendingCall(true) },
                                    containerColor = ClaySuccess,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("confirm_call_yes_button")
                                ) {
                                    Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Yes, Call")
                                }
                                ClayButton(
                                    onClick = { onConfirmPendingCall(false) },
                                    containerColor = ClayError,
                                    modifier = Modifier
                                        .weight(0.8f)
                                        .testTag("confirm_call_no_button")
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("No")
                                }
                            }
                        }

                        if (brain.callCandidates.isNotEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.Call, contentDescription = null, tint = character.accentColor)
                                Text(
                                    text = "Multiple Matches • Say Name or Number",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            brain.callCandidates.forEachIndexed { idx, candidate ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(LocalClayPalette.current.surface)
                                        .border(1.dp, character.accentColor.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                                        .clickable { onSelectCallCandidate(candidate) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                        .testTag("call_candidate_$idx"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${idx + 1}. ${candidate.displayName}", style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = candidate.phoneNumber,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    ClayPillBadge(text = "Select", accentColor = character.accentColor, leadingDot = false)
                                }
                            }
                        }

                        if (brain.isDraftTyped) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.EditNote, contentDescription = null, tint = character.accentColor)
                                Text(
                                    text = "Current Message Draft",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Text(
                                text = "\"${brain.draftMessage}\"",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(LocalClayPalette.current.surface)
                                    .padding(12.dp)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ClayButton(
                                    onClick = onReadDraftAloud,
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Read Aloud", style = MaterialTheme.typography.labelMedium)
                                }
                                ClayButton(
                                    onClick = onSendDraftNow,
                                    containerColor = ClaySuccess,
                                    modifier = Modifier.weight(0.9f)
                                ) {
                                    Text("Sent", style = MaterialTheme.typography.labelMedium)
                                }
                                ClayButton(
                                    onClick = onClearDraft,
                                    containerColor = ClayError,
                                    modifier = Modifier.weight(0.8f)
                                ) {
                                    Text("Clear", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Local AI Brain Live Console
        item {
            ClayCard(accentGlow = character.accentColor) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Psychology,
                            contentDescription = "Local AI Brain",
                            tint = character.accentColor
                        )
                        Column {
                            Text(
                                text = "Voice Control & AI Console",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "English & বাংলা: Read screen • Search WhatsApp/Telegram • Call • Type • Sent",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickChips.forEach { phrase ->
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(character.accentColor.copy(alpha = 0.13f))
                                    .border(1.dp, character.accentColor.copy(alpha = 0.3f), CircleShape)
                                    .clickable { onSubmitCommand(phrase) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = phrase,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = commandInput,
                            onValueChange = { commandInput = it },
                            placeholder = { Text("Say or type: 'Open WhatsApp', 'Call Ali', 'Type I will be late'...") },
                            singleLine = true,
                            shape = RoundedCornerShape(20.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = character.accentColor,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    onSubmitCommand(commandInput)
                                    commandInput = ""
                                }
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("brain_command_input")
                        )
                        IconButton(
                            onClick = {
                                onSubmitCommand(commandInput)
                                commandInput = ""
                            },
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(character.accentColor)
                                .testTag("brain_command_send")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "Send test command",
                                tint = Color.White
                            )
                        }
                    }
                }
            }
        }

        // 5. Recent Brain Decisions
        if (brain.history.isNotEmpty()) {
            item {
                Text(
                    text = "Recent Brain Activity",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            items(brain.history.take(6), key = { it.id }) { entry ->
                BrainHistoryCard(entry = entry, accentColor = character.accentColor)
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun ReadinessRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    isReady: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(LocalClayPalette.current.surface)
            .clickable(onClick = onClick)
            .padding(12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background((if (isReady) ClaySuccess else ClayWarning).copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isReady) ClaySuccess else ClayWarning,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = if (isReady) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
            contentDescription = if (isReady) "Ready" else "Action needed",
            tint = if (isReady) ClaySuccess else ClayWarning
        )
    }
}

@Composable
private fun BrainHistoryCard(entry: BrainLogEntry, accentColor: Color) {
    val timeStr = remember(entry.timestampMs) {
        SimpleDateFormat("h:mm:ss a", Locale.getDefault()).format(Date(entry.timestampMs))
    }
    ClayCard(contentPadding = PaddingValues(14.dp), cornerRadius = 22.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${entry.intentLabel} • ${entry.detectedLanguage}",
                    style = MaterialTheme.typography.labelMedium,
                    color = accentColor,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = timeStr,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "You: \"${entry.spokenText}\"",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Meo: ${entry.responseText}",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
