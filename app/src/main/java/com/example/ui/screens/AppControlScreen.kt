package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.apps.InstalledApkItem
import com.example.data.AuraConfig
import com.example.data.ControlledAppInfo
import com.example.ui.theme.ClayButton
import com.example.ui.theme.ClayCard
import com.example.ui.theme.ClayError
import com.example.ui.theme.ClayPillBadge
import com.example.ui.theme.ClaySuccess
import com.example.ui.theme.ClayWarning
import com.example.ui.theme.LocalClayPalette

@Composable
fun AppControlScreen(
    config: AuraConfig,
    installedApks: List<InstalledApkItem>,
    isLoadingApks: Boolean,
    onImportApkFile: () -> Unit,
    onAddManualPackage: (packageName: String, displayName: String) -> Unit,
    onRefreshApks: () -> Unit,
    onToggleControlledApk: (InstalledApkItem) -> Unit,
    onToggleAppPasswordLock: (ControlledAppInfo) -> Unit,
    onUpdateVoiceAlias: (ControlledAppInfo, String) -> Unit,
    onRemoveControlledApp: (String) -> Unit,
    onStartApk: (packageName: String, displayName: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = config.selectedCharacter.accentColor
    var searchQuery by remember { mutableStateOf("") }
    var showAddPackageDialog by remember { mutableStateOf(false) }
    var aliasEditTarget by remember { mutableStateOf<ControlledAppInfo?>(null) }

    val controlledPkgSet by remember(config.controlledApps) {
        derivedStateOf { config.controlledApps.map { it.packageName }.toSet() }
    }

    val filteredInstalled by remember(installedApks, searchQuery) {
        derivedStateOf {
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) installedApks
            else installedApks.filter {
                it.displayName.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("app_control_screen"),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Import App Control Header Card
        item {
            ClayCard(accentGlow = accent) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Import App Control & APK Start",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Choose which APKs Aura can launch or message via voice, lock sensitive apps behind your phone password, or import any .apk package.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ClayButton(
                            onClick = onImportApkFile,
                            containerColor = accent,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("import_apk_file_button")
                        ) {
                            Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import .APK", style = MaterialTheme.typography.labelLarge)
                        }

                        ClayButton(
                            onClick = { showAddPackageDialog = true },
                            containerColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("add_package_button")
                        ) {
                            Icon(Icons.Rounded.AddCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add Package", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }

        // 2. Controlled APKs Section (with Start APK & Phone Password lock toggle)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Aura Controlled APKs (${config.controlledApps.size})",
                    style = MaterialTheme.typography.titleLarge
                )
                if (config.controlledApps.isNotEmpty()) {
                    ClayPillBadge(text = "Voice Ready", accentColor = ClaySuccess)
                }
            }
        }

        if (config.controlledApps.isEmpty()) {
            item {
                ClayCard {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Android,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "No controlled APKs selected yet",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Enable installed apps below or tap 'Import .APK' to let Aura launch them with 'Open [App]' or '[App] খোলো'.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(config.controlledApps, key = { "ctrl_${it.packageName}" }) { app ->
                ControlledApkCard(
                    app = app,
                    accent = accent,
                    onStartApk = { onStartApk(app.packageName, app.displayName) },
                    onTogglePasswordLock = { onToggleAppPasswordLock(app) },
                    onEditAlias = { aliasEditTarget = app },
                    onRemove = { onRemoveControlledApp(app.packageName) }
                )
            }
        }

        // 3. Installed Device APKs Picker
        item {
            ClayCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Installed Device APKs",
                            style = MaterialTheme.typography.titleLarge
                        )
                        IconButton(
                            onClick = onRefreshApks,
                            modifier = Modifier.testTag("refresh_apks_button")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh installed APKs")
                        }
                    }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        placeholder = { Text("Search installed APKs...") },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("search_apks_input")
                    )

                    if (isLoadingApks) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = accent)
                        }
                    }
                }
            }
        }

        items(filteredInstalled, key = { "inst_${it.packageName}" }) { apk ->
            val isControlled = apk.packageName in controlledPkgSet
            InstalledApkRow(
                apk = apk,
                isControlled = isControlled,
                accent = accent,
                onToggle = { onToggleControlledApk(apk) },
                onStartApk = { onStartApk(apk.packageName, apk.displayName) }
            )
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showAddPackageDialog) {
        AddManualPackageDialog(
            onDismiss = { showAddPackageDialog = false },
            onConfirm = { pkg, label ->
                onAddManualPackage(pkg, label)
                showAddPackageDialog = false
            }
        )
    }

    aliasEditTarget?.let { target ->
        EditVoiceAliasDialog(
            app = target,
            onDismiss = { aliasEditTarget = null },
            onSave = { newAlias ->
                onUpdateVoiceAlias(target, newAlias)
                aliasEditTarget = null
            }
        )
    }
}

@Composable
private fun ControlledApkCard(
    app: ControlledAppInfo,
    accent: Color,
    onStartApk: () -> Unit,
    onTogglePasswordLock: () -> Unit,
    onEditAlias: () -> Unit,
    onRemove: () -> Unit
) {
    ClayCard(
        accentGlow = if (app.requirePhonePassword) ClayWarning else accent,
        contentPadding = PaddingValues(16.dp),
        cornerRadius = 24.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = app.displayName,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (app.isImportedApk) {
                            ClayPillBadge(text = "Imported", accentColor = accent, leadingDot = false)
                        }
                    }
                    Text(
                        text = app.packageName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Voice keyword: \"${app.voiceAlias}\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = accent
                    )
                }

                IconButton(onClick = onEditAlias) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Edit voice alias")
                }
                IconButton(onClick = onRemove) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove controlled APK", tint = ClayError)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ClayButton(
                    onClick = onStartApk,
                    containerColor = accent,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("start_apk_${app.packageName}")
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Start APK", style = MaterialTheme.typography.labelLarge)
                }

                ClayButton(
                    onClick = onTogglePasswordLock,
                    containerColor = if (app.requirePhonePassword) ClayWarning else LocalClayPalette.current.surface,
                    contentColor = if (app.requirePhonePassword) Color.White else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (app.requirePhonePassword) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (app.requirePhonePassword) "Phone Lock ON" else "No Lock",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun InstalledApkRow(
    apk: InstalledApkItem,
    isControlled: Boolean,
    accent: Color,
    onToggle: () -> Unit,
    onStartApk: () -> Unit
) {
    val iconBitmap = remember(apk.packageName) { drawableToBitmap(apk.icon) }

    ClayCard(contentPadding = PaddingValues(12.dp), cornerRadius = 20.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap.asImageBitmap(),
                    contentDescription = apk.displayName,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Android, contentDescription = null, tint = accent)
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = apk.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = apk.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onStartApk,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f))
                    .border(1.dp, accent.copy(alpha = 0.3f), CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Start ${apk.displayName}",
                    tint = accent
                )
            }

            Switch(
                checked = isControlled,
                onCheckedChange = { onToggle() },
                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = accent),
                modifier = Modifier.testTag("toggle_apk_${apk.packageName}")
            )
        }
    }
}

@Composable
private fun AddManualPackageDialog(
    onDismiss: () -> Unit,
    onConfirm: (packageName: String, displayName: String) -> Unit
) {
    var packageName by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import APK by Package ID") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = packageName,
                    onValueChange = { packageName = it },
                    label = { Text("Package name (e.g. com.whatsapp)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Voice name (e.g. WhatsApp)") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(packageName, displayName) }) {
                Text("Import")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun EditVoiceAliasDialog(
    app: ControlledAppInfo,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var alias by remember(app) { mutableStateOf(app.voiceAlias) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Voice Alias for ${app.displayName}") },
        text = {
            OutlinedTextField(
                value = alias,
                onValueChange = { alias = it },
                label = { Text("Say 'Open [alias]' or '[alias] খোলো'") },
                singleLine = true
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(alias) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun drawableToBitmap(drawable: Drawable?): Bitmap? {
    if (drawable == null) return null
    if (drawable is BitmapDrawable && drawable.bitmap != null) return drawable.bitmap
    val width = drawable.intrinsicWidth.coerceIn(48, 128)
    val height = drawable.intrinsicHeight.coerceIn(48, 128)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bitmap
}
