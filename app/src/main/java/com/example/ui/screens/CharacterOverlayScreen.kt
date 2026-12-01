package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FaceRetouchingNatural
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.AuraCharacter
import com.example.data.AuraConfig
import com.example.ui.theme.ClayAnimeAvatar
import com.example.ui.theme.ClayButton
import com.example.ui.theme.ClayCard
import com.example.ui.theme.ClayPillBadge
import com.example.ui.theme.LocalClayPalette

@Composable
fun CharacterOverlayScreen(
    config: AuraConfig,
    onSelectCharacter: (AuraCharacter) -> Unit,
    onSaveWakeName: (String) -> Unit,
    onToggleOverlayWhileSleeping: (Boolean) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedChar = config.selectedCharacter
    var wakeNameDraft by remember(config.wakeName) { mutableStateOf(config.wakeName) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("character_overlay_screen"),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Live Floating Claymorphic Overlay Preview
        item {
            ClayCard(
                accentGlow = selectedChar.accentColor,
                contentPadding = PaddingValues(20.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = selectedChar.accentColor
                        )
                        Text(
                            text = "Floating Overlay Live Preview",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    Text(
                        text = "This cute claymorphism girl character floats above your apps whenever Aura wakes up.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Simulated floating pill preview
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        selectedChar.softSurfaceColor,
                                        LocalClayPalette.current.surface
                                    )
                                )
                            )
                            .padding(18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .shadow(
                                    elevation = 16.dp,
                                    shape = RoundedCornerShape(30.dp),
                                    ambientColor = selectedChar.accentColor,
                                    spotColor = selectedChar.accentColor
                                )
                                .clip(RoundedCornerShape(30.dp))
                                .background(Color(selectedChar.overlayBgArgb))
                                .border(2.dp, Color.White, RoundedCornerShape(30.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ClayAnimeAvatar(
                                drawableRes = selectedChar.avatarRes,
                                contentDescription = selectedChar.title,
                                accentColor = selectedChar.accentColor,
                                isAlive = true,
                                size = 52.dp
                            )
                            Column {
                                Text(
                                    text = "${config.wakeName.replaceFirstChar { it.uppercase() }} • Alive & Listening",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color(0xFF231D3A)
                                )
                                Text(
                                    text = "হ্যাঁ, আমি শুনছি! বলুন কি করতে হবে?",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFF564D75)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Overlay Character Choice 1 to 3
        item {
            ClayCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FaceRetouchingNatural,
                            contentDescription = null,
                            tint = selectedChar.accentColor
                        )
                        Text(
                            text = "Overlay Character Choice (1 to 3)",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }

                    AuraCharacter.entries.forEach { character ->
                        val isSelected = character == selectedChar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .shadow(
                                    elevation = if (isSelected) 10.dp else 2.dp,
                                    shape = RoundedCornerShape(24.dp),
                                    ambientColor = character.accentColor.copy(alpha = 0.4f)
                                )
                                .clip(RoundedCornerShape(24.dp))
                                .background(
                                    if (isSelected) character.softSurfaceColor
                                    else LocalClayPalette.current.surface
                                )
                                .border(
                                    width = if (isSelected) 2.5.dp else 1.dp,
                                    color = if (isSelected) character.accentColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                                    shape = RoundedCornerShape(24.dp)
                                )
                                .clickable { onSelectCharacter(character) }
                                .padding(14.dp)
                                .testTag("character_choice_${character.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(22.dp))
                                    .border(2.dp, Color.White, RoundedCornerShape(22.dp))
                            ) {
                                Image(
                                    painter = painterResource(id = character.avatarRes),
                                    contentDescription = character.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                ClayPillBadge(
                                    text = character.styleTag,
                                    accentColor = character.accentColor,
                                    leadingDot = false
                                )
                                Text(
                                    text = character.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = if (isSelected) Color(0xFF231D3A) else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = character.subtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isSelected) Color(0xFF5A5175) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Selected character",
                                    tint = character.accentColor,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Wake Name & Overlay Behavior
        item {
            ClayCard {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RecordVoiceOver,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Assistant Wake Name & Visibility",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = wakeNameDraft,
                            onValueChange = { wakeNameDraft = it },
                            label = { Text("Wake Word (Default: Aura)") },
                            singleLine = true,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("wake_name_input")
                        )
                        ClayButton(
                            onClick = { onSaveWakeName(wakeNameDraft) },
                            containerColor = selectedChar.accentColor,
                            modifier = Modifier.testTag("save_wake_name_button")
                        ) {
                            Text("Save")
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
                                text = "Keep Character Visible While Sleeping",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Pins ${selectedChar.title} gently on screen even in Sleep mode",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = config.showOverlayWhileSleeping,
                            onCheckedChange = onToggleOverlayWhileSleeping,
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = selectedChar.accentColor),
                            modifier = Modifier.testTag("keep_overlay_switch")
                        )
                    }

                    ClayButton(
                        onClick = onOpenAccessibilitySettings,
                        containerColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_accessibility_button")
                    ) {
                        Text("Open Android Accessibility Settings")
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}
