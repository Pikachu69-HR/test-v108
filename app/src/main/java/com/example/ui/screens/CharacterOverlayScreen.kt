package com.example.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FaceRetouchingNatural
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.data.AuraCharacter
import com.example.data.AuraConfig
import com.example.data.VoiceProfile
import com.example.ui.theme.ClayAnimeAvatar
import com.example.ui.theme.ClayButton
import com.example.ui.theme.ClayCard
import com.example.ui.theme.ClayPillBadge
import com.example.ui.theme.LocalClayPalette

@Composable
fun CharacterOverlayScreen(
    config: AuraConfig,
    onSelectCharacter: (AuraCharacter) -> Unit,
    onSelectVoiceProfile: (VoiceProfile) -> Unit,
    onToggleVoiceReply: (Boolean) -> Unit,
    onTestVoiceProfile: (VoiceProfile) -> Unit,
    onSaveWakeName: (String) -> Unit,
    onToggleOverlayWhileSleeping: (Boolean) -> Unit,
    onOverlayOpacityChange: (Float) -> Unit,
    onToggleOverlayClickThrough: (Boolean) -> Unit,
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
        // 1. Transparent Floating Overlay Live Preview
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
                            text = "Transparent Overlay Live Preview",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    Text(
                        text = "Drag the floating character anywhere on screen or tap her to wake/sleep. Adjust glass transparency below.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Checkered wallpaper preview showing real transparency
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(118.dp)
                            .clip(RoundedCornerShape(24.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val cell = 18.dp.toPx()
                            val cols = (size.width / cell).toInt() + 1
                            val rows = (size.height / cell).toInt() + 1
                            for (r in 0..rows) {
                                for (c in 0..cols) {
                                    val even = (r + c) % 2 == 0
                                    drawRect(
                                        color = if (even) Color(0xFFDAD3EC) else Color(0xFFEEEAF9),
                                        topLeft = Offset(c * cell, r * cell),
                                        size = Size(cell, cell)
                                    )
                                }
                            }
                        }

                        val previewBg = Color(selectedChar.overlayBgRgb).copy(alpha = config.overlayOpacity)
                        Row(
                            modifier = Modifier
                                .padding(horizontal = 14.dp)
                                .shadow(
                                    elevation = 12.dp,
                                    shape = RoundedCornerShape(30.dp),
                                    ambientColor = selectedChar.accentColor,
                                    spotColor = selectedChar.accentColor
                                )
                                .clip(RoundedCornerShape(30.dp))
                                .background(previewBg)
                                .border(2.dp, Color.White.copy(alpha = 0.88f), RoundedCornerShape(30.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ClayAnimeAvatar(
                                drawableRes = selectedChar.avatarRes,
                                contentDescription = selectedChar.title,
                                accentColor = selectedChar.accentColor,
                                isAlive = true,
                                size = 50.dp
                            )
                            Column {
                                Text(
                                    text = "${config.wakeName.replaceFirstChar { it.uppercase() }} • Alive",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color(0xFF231D3A)
                                )
                                Text(
                                    text = "Kemon achen Master? Ami ready!",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFF42395E)
                                )
                            }
                        }
                    }

                    // Transparency Slider
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.Opacity, contentDescription = null, tint = selectedChar.accentColor, modifier = Modifier.size(18.dp))
                                Text("Overlay Glass Opacity", style = MaterialTheme.typography.titleMedium)
                            }
                            Text(
                                text = "${(config.overlayOpacity * 100).toInt()}%",
                                style = MaterialTheme.typography.labelLarge,
                                color = selectedChar.accentColor
                            )
                        }
                        Slider(
                            value = config.overlayOpacity,
                            onValueChange = onOverlayOpacityChange,
                            valueRange = 0.30f..0.96f,
                            colors = SliderDefaults.colors(
                                thumbColor = selectedChar.accentColor,
                                activeTrackColor = selectedChar.accentColor
                            ),
                            modifier = Modifier.testTag("overlay_opacity_slider")
                        )
                    }
                }
            }
        }

        // 2. Anime Girl Voice Selection (Hinata Naruto Voice)
        item {
            ClayCard(accentGlow = selectedChar.accentColor) {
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
                                imageVector = Icons.Rounded.VolumeUp,
                                contentDescription = null,
                                tint = selectedChar.accentColor
                            )
                            Text(
                                text = "Response Voice (Hinata Mode)",
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                        Switch(
                            checked = config.voiceReplyEnabled,
                            onCheckedChange = onToggleVoiceReply,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = selectedChar.accentColor
                            ),
                            modifier = Modifier.testTag("voice_reply_switch")
                        )
                    }

                    VoiceProfile.entries.forEach { profile ->
                        val selected = config.voiceProfile == profile
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(
                                    if (selected) selectedChar.softSurfaceColor
                                    else LocalClayPalette.current.surface
                                )
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) selectedChar.accentColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                                    shape = RoundedCornerShape(20.dp)
                                )
                                .clickable { onSelectVoiceProfile(profile) }
                                .padding(12.dp)
                                .testTag("voice_profile_${profile.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = if (selected) selectedChar.accentColor else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = profile.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (selected) Color(0xFF231D3A) else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = profile.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (selected) Color(0xFF564D75) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Selected voice",
                                    tint = selectedChar.accentColor
                                )
                            }
                        }
                    }

                    ClayButton(
                        onClick = { onTestVoiceProfile(config.voiceProfile) },
                        containerColor = selectedChar.accentColor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("test_hinata_voice_button")
                    ) {
                        Icon(Icons.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Hear Hinata Greeting Voice", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // 3. Overlay Character Choice 1 to 3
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
                                    .size(70.dp)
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

        // 4. Wake Name & Overlay Behavior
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
                            text = "Wake Name & Overlay Controls",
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
                            label = { Text("Wake Word (Default: Meo)") },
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
                                text = "Show Transparent Icon While Sleeping",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Keep ${selectedChar.title} gently visible while listening in sleep mode",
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
                                text = "Pass-Through Touches (Non-Draggable)",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Let taps pass straight through the transparent overlay",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = config.overlayClickThrough,
                            onCheckedChange = onToggleOverlayClickThrough,
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = selectedChar.accentColor),
                            modifier = Modifier.testTag("click_through_switch")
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
