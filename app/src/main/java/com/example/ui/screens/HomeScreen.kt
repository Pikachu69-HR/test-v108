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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Translate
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
import com.example.service.VoiceServiceStatus
import com.example.ui.PermissionsSnapshot
import com.example.ui.theme.ClayAnimeAvatar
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
    onSelectLanguage: (BrainLanguage) -> Unit,
    onSubmitCommand: (String) -> Unit,
    onRequestMicPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onNavigateTab: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val character = config.selectedCharacter
    val isAlive = serviceStatus.isRunning || brain.mode != AssistantMode.SLEEP
    var commandInput by remember { mutableStateOf("") }

    val quickChips = remember(config.wakeName, config.brainLanguage) {
        val wake = config.wakeName
        listOf(
            "Hey $wake",
            "অরা, ব্যাটারি বলো",
            "Open WhatsApp",
            "হোয়াটসঅ্যাপ খোলো",
            "Lock phone",
            "ফোন লক করো",
            "Time",
            "ঘুমাও"
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("home_screen_list"),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Hero Alive Aura Card
        item {
            ClayCard(
                accentGlow = character.accentColor,
                contentPadding = PaddingValues(20.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ClayAnimeAvatar(
                            drawableRes = character.avatarRes,
                            contentDescription = "${character.title} claymorphism avatar",
                            accentColor = character.accentColor,
                            isAlive = isAlive,
                            size = 86.dp
                        )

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
                                ClayPillBadge(
                                    text = if (serviceStatus.isRunning) "ALIVE" else "STANDBY",
                                    accentColor = if (serviceStatus.isRunning) ClaySuccess else character.accentColor
                                )
                            }
                            Text(
                                text = "${character.title} • ${brain.mode.labelEn}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = brain.statusBanner,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Mic RMS level animation when listening
                    AnimatedVisibility(visible = serviceStatus.isRunning) {
                        val animatedLevel by animateFloatAsState(
                            targetValue = serviceStatus.micLevel.coerceIn(0.06f, 1f),
                            animationSpec = spring(),
                            label = "mic_rms"
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = "Microphone activity",
                                        tint = character.accentColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = if (serviceStatus.partialTranscript.isNotEmpty()) {
                                            "Heard: \"${serviceStatus.partialTranscript}\""
                                        } else {
                                            "Offline Brain Listening (${serviceStatus.activeLocaleTag})"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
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
                                text = if (serviceStatus.isRunning) "Stop Aura" else "Start Aura",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        ClayButton(
                            onClick = onToggleWakeSleep,
                            containerColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .weight(0.85f)
                                .testTag("wake_sleep_toggle_button")
                        ) {
                            Text(
                                text = if (brain.mode == AssistantMode.SLEEP) "Wake Overlay" else "Sleep",
                                style = MaterialTheme.typography.labelLarge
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
                                text = "100% on-device Bangla & English voice command engine",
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
                            val bg = if (selected) {
                                character.accentColor
                            } else {
                                LocalClayPalette.current.surface
                            }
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
                        subtitle = if (permissions.hasMic) "Ready for offline voice & voiceprint" else "Tap to grant microphone permission",
                        isReady = permissions.hasMic,
                        onClick = onRequestMicPermission,
                        testTag = "readiness_mic"
                    )
                    ReadinessRow(
                        icon = Icons.Rounded.AccessibilityNew,
                        title = "Accessibility Overlay & Controls",
                        subtitle = if (permissions.isAccessibilityEnabled) "Connected • Claymorphic overlay active" else "Enable Meo in Accessibility Settings",
                        isReady = permissions.isAccessibilityEnabled,
                        onClick = onOpenAccessibilitySettings,
                        testTag = "readiness_accessibility"
                    )
                    ReadinessRow(
                        icon = Icons.Rounded.Lock,
                        title = "Owner Voice & Phone Password",
                        subtitle = buildString {
                            append(if (config.voiceprint != null) "Voiceprint enrolled" else "Enroll 5 voice samples")
                            append(" • ")
                            append(if (permissions.isDeviceSecure) "Phone Password active" else "App PIN fallback")
                        },
                        isReady = config.voiceprint != null,
                        onClick = { onNavigateTab(3) },
                        testTag = "readiness_security"
                    )
                    ReadinessRow(
                        icon = Icons.Rounded.Apps,
                        title = "Controlled APKs (${config.controlledApps.size})",
                        subtitle = if (config.controlledApps.isNotEmpty()) {
                            config.controlledApps.take(3).joinToString(", ") { it.displayName }
                        } else {
                            "Import or choose which APKs Aura controls"
                        },
                        isReady = config.controlledApps.isNotEmpty(),
                        onClick = { onNavigateTab(2) },
                        testTag = "readiness_apps"
                    )
                }
            }
        }

        // 4. Local AI Brain Live Console (Bangla & English Command Tester)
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
                                text = "Local AI Brain Console",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "Test Bangla (বাংলা) or English voice phrases instantly",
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
                            placeholder = { Text("Type command (e.g. 'হোয়াটসঅ্যাপ খোলো' or 'open chrome')") },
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
                text = "Aura: ${entry.responseText}",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
