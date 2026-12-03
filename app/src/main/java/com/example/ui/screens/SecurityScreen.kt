package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.AuraConfig
import com.example.ui.EnrollmentUiState
import com.example.ui.PermissionsSnapshot
import com.example.ui.theme.ClayButton
import com.example.ui.theme.ClayCard
import com.example.ui.theme.ClayError
import com.example.ui.theme.ClayPillBadge
import com.example.ui.theme.ClaySuccess
import com.example.ui.theme.ClayWarning
import com.example.ui.theme.LocalClayPalette

@Composable
fun SecurityScreen(
    config: AuraConfig,
    enrollment: EnrollmentUiState,
    permissions: PermissionsSnapshot,
    onRequestFingerprintOrPasswordUnlock: () -> Unit,
    onVerifyAppPin: (String) -> Boolean,
    onSaveAppPin: (String) -> Unit,
    onLockSecurityNow: () -> Unit,
    onToggleRequirePhonePassword: (Boolean) -> Unit,
    onToggleRequireOwnerVoice: (Boolean) -> Unit,
    onThresholdChange: (Float) -> Unit,
    onRecordNextSample: () -> Unit,
    onVerifyVoiceNow: () -> Unit,
    onClearVoiceprint: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = config.selectedCharacter.accentColor
    // Once verified once via Fingerprint/Password/PIN, stored persistently in config.isOwnerIdentityVerified!
    val effectiveUnlocked = !config.requirePhonePasswordForSecurity || config.isOwnerIdentityVerified
    var showSetPinDialog by remember { mutableStateOf(false) }
    var showVerifyPinDialog by remember { mutableStateOf(false) }
    var pinError by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("security_screen"),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. One-Time Fingerprint / Phone Password Security Gate
        item {
            ClayCard(accentGlow = if (effectiveUnlocked) ClaySuccess else ClayWarning) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = if (effectiveUnlocked) ClaySuccess else ClayWarning
                            )
                            Text(
                                text = "One-Time Fingerprint Gate",
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                        ClayPillBadge(
                            text = if (config.isOwnerIdentityVerified) "VERIFIED & SAVED" else if (effectiveUnlocked) "OPEN" else "LOCKED",
                            accentColor = if (effectiveUnlocked) ClaySuccess else ClayWarning
                        )
                    }

                    Text(
                        text = when {
                            config.isOwnerIdentityVerified -> "Your fingerprint / phone password is verified and saved permanently. You will not be asked to verify again."
                            permissions.isBiometricReady -> "Verify your fingerprint once—Meo will store it securely so you never need to repeat it."
                            permissions.isDeviceSecure -> "${permissions.biometricStatusMessage} You can use your device PIN/password or App PIN instead."
                            else -> "${permissions.biometricStatusMessage} Set an App Security PIN once or turn off the gate below—voice assistant works without biometrics."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!effectiveUnlocked) {
                            ClayButton(
                                onClick = {
                                    if (permissions.isBiometricReady || permissions.isDeviceSecure) {
                                        onRequestFingerprintOrPasswordUnlock()
                                    } else if (config.appPinHash != null) {
                                        showVerifyPinDialog = true
                                    } else {
                                        showSetPinDialog = true
                                    }
                                },
                                containerColor = ClayWarning,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("unlock_security_button")
                            ) {
                                Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = when {
                                        permissions.isBiometricReady -> "Verify Fingerprint Once"
                                        permissions.isDeviceSecure -> "Verify Phone Password"
                                        else -> "Set / Enter App PIN"
                                    },
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        } else {
                            ClayButton(
                                onClick = { showSetPinDialog = true },
                                containerColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("set_app_pin_button")
                            ) {
                                Icon(Icons.Rounded.Password, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (config.appPinHash == null) "Set App PIN" else "Change PIN",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            if (config.isOwnerIdentityVerified && config.requirePhonePasswordForSecurity) {
                                ClayButton(
                                    onClick = onLockSecurityNow,
                                    containerColor = LocalClayPalette.current.surface,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(0.75f)
                                ) {
                                    Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Re-Lock", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(LocalClayPalette.current.surface)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Require Initial Fingerprint / Password",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Once verified, remains unlocked across restarts",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.requirePhonePasswordForSecurity,
                            onCheckedChange = {
                                if (effectiveUnlocked) onToggleRequirePhonePassword(it)
                                else if (permissions.isDeviceSecure) onRequestFingerprintOrPasswordUnlock()
                                else showVerifyPinDialog = true
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = accent)
                        )
                    }
                }
            }
        }

        // 2. Owner Voiceprint Enrollment & Speaker Gate
        item {
            ClayCard(accentGlow = accent) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = accent
                            )
                            Text(
                                text = "Owner Voiceprint",
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                        ClayPillBadge(
                            text = if (config.voiceprint != null) "ENROLLED" else "${enrollment.samplesCollected}/5 SAMPLES",
                            accentColor = if (config.voiceprint != null) ClaySuccess else accent
                        )
                    }

                    Text(
                        text = enrollment.statusMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    val micLevelAnim by animateFloatAsState(
                        targetValue = enrollment.liveMicLevel.coerceIn(0.05f, 1f),
                        animationSpec = spring(),
                        label = "enroll_mic_level"
                    )

                    if (enrollment.isRecording || enrollment.isVerifying) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = accent)
                            LinearProgressIndicator(
                                progress = { micLevelAnim },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(8.dp)
                                    .clip(CircleShape),
                                color = accent,
                                trackColor = accent.copy(alpha = 0.18f)
                            )
                        }
                    } else {
                        LinearProgressIndicator(
                            progress = {
                                if (config.voiceprint != null) 1f
                                else enrollment.samplesCollected / 5f
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(CircleShape),
                            color = if (config.voiceprint != null) ClaySuccess else accent,
                            trackColor = accent.copy(alpha = 0.15f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ClayButton(
                            onClick = {
                                if (effectiveUnlocked) onRecordNextSample()
                                else if (permissions.isDeviceSecure) onRequestFingerprintOrPasswordUnlock()
                                else showVerifyPinDialog = true
                            },
                            enabled = !enrollment.isRecording && !enrollment.isVerifying,
                            containerColor = accent,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("record_voice_sample_button")
                        ) {
                            Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = when {
                                    enrollment.isRecording -> "Recording..."
                                    config.voiceprint != null -> "Re-Enroll (${enrollment.samplesCollected}/5)"
                                    else -> "Record (${enrollment.samplesCollected}/5)"
                                },
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        ClayButton(
                            onClick = onVerifyVoiceNow,
                            enabled = config.voiceprint != null && !enrollment.isRecording && !enrollment.isVerifying,
                            containerColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .weight(0.85f)
                                .testTag("verify_voice_button")
                        ) {
                            Text(
                                text = if (enrollment.isVerifying) "Testing..." else "Test Match",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(LocalClayPalette.current.surface)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Enforce Owner Voice Only",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Ignore strangers' voices when enrolled",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.requireOwnerVoice,
                            onCheckedChange = {
                                if (effectiveUnlocked) onToggleRequireOwnerVoice(it)
                                else if (permissions.isDeviceSecure) onRequestFingerprintOrPasswordUnlock()
                                else showVerifyPinDialog = true
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = accent)
                        )
                    }

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Voiceprint Match Strictness",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "${(config.voiceprintThreshold * 100).toInt()}%",
                                style = MaterialTheme.typography.labelLarge,
                                color = accent
                            )
                        }
                        Slider(
                            value = config.voiceprintThreshold,
                            onValueChange = { if (effectiveUnlocked) onThresholdChange(it) },
                            valueRange = 0.50f..0.90f,
                            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                        )
                    }

                    if (config.voiceprint != null) {
                        TextButton(
                            onClick = {
                                if (effectiveUnlocked) onClearVoiceprint()
                                else if (permissions.isDeviceSecure) onRequestFingerprintOrPasswordUnlock()
                                else showVerifyPinDialog = true
                            },
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text("Reset Enrolled Voiceprint", color = ClayError)
                        }
                    }
                }
            }
        }

        // 3. Android Security Policy Transparency Note
        item {
            ClayCard(contentPadding = PaddingValues(16.dp)) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LockOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Lock & Unlock Security Boundary",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Meo can lock your phone instantly ('lock phone' / 'ফোন লক করো'), and Android requires your fingerprint, face, or phone password to unlock the device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showSetPinDialog) {
        PinEntryDialog(
            title = "Set App Security PIN",
            subtitle = "Enter a 4–8 digit PIN to protect Meo security settings.",
            errorText = pinError,
            onDismiss = {
                pinError = null
                showSetPinDialog = false
            },
            onConfirm = { pin ->
                if (pin.length < 4) {
                    pinError = "PIN must be at least 4 digits"
                } else {
                    pinError = null
                    onSaveAppPin(pin)
                    showSetPinDialog = false
                }
            }
        )
    }

    if (showVerifyPinDialog) {
        PinEntryDialog(
            title = "Enter App Security PIN",
            subtitle = "Verify your PIN once to keep security unlocked.",
            errorText = pinError,
            onDismiss = {
                pinError = null
                showVerifyPinDialog = false
            },
            onConfirm = { pin ->
                if (onVerifyAppPin(pin)) {
                    pinError = null
                    showVerifyPinDialog = false
                } else {
                    pinError = "Incorrect PIN. Try again."
                }
            }
        )
    }
}

@Composable
private fun PinEntryDialog(
    title: String,
    subtitle: String,
    errorText: String?,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 8) pin = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Numeric PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    isError = errorText != null
                )
                if (errorText != null) {
                    Text(errorText, color = ClayError, style = MaterialTheme.typography.labelMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(pin) }) {
                Text("Confirm")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
