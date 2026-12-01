package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FaceRetouchingNatural
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.FaceRetouchingNatural
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.AuraViewModel
import com.example.ui.screens.AppControlScreen
import com.example.ui.screens.CharacterOverlayScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SecurityScreen
import com.example.ui.theme.LocalClayPalette
import com.example.ui.theme.MeoTheme

class MainActivity : ComponentActivity() {

    private val viewModel: AuraViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MeoTheme {
                MeoAppRoot(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissions()
    }
}

private enum class MeoTab(
    val title: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    HUB("Aura", Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome, "tab_aura"),
    CHARACTER("Character", Icons.Rounded.FaceRetouchingNatural, Icons.Outlined.FaceRetouchingNatural, "tab_character"),
    APPS("APK Control", Icons.Rounded.Apps, Icons.Outlined.Apps, "tab_apps"),
    SECURITY("Security", Icons.Rounded.Security, Icons.Outlined.Security, "tab_security")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MeoAppRoot(viewModel: AuraViewModel) {
    val context = LocalContext.current
    val config by viewModel.config.collectAsStateWithLifecycle()
    val brain by viewModel.brainSnapshot.collectAsStateWithLifecycle()
    val serviceStatus by viewModel.serviceStatus.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val installedApks by viewModel.installedApks.collectAsStateWithLifecycle()
    val isLoadingApks by viewModel.isLoadingApks.collectAsStateWithLifecycle()
    val enrollment by viewModel.enrollmentState.collectAsStateWithLifecycle()
    val isSecurityUnlocked by viewModel.isSecurityUnlocked.collectAsStateWithLifecycle()
    val pendingProtectedApp by viewModel.pendingPasswordUnlockApp.collectAsStateWithLifecycle()
    val toastMsg by viewModel.uiToastMessage.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    BackHandler(enabled = selectedTab != 0) {
        selectedTab = 0
    }

    LaunchedEffect(toastMsg) {
        val msg = toastMsg
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeToast()
        }
    }

    // Runtime permission launcher
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshPermissions()
    }

    // Request essential runtime permissions cleanly once
    LaunchedEffect(Unit) {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.READ_CONTACTS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionLauncher.launch(perms)
    }

    // SAF .apk importer launcher
    val apkPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importApkFromUri(uri)
        }
    }

    // Phone password unlock launcher for Security Tab
    val securityPasswordLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.unlockSecurityGate()
        }
    }

    // Phone password unlock launcher for Password-Locked Controlled APKs
    val protectedAppPasswordLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val pending = pendingProtectedApp
        if (result.resultCode == Activity.RESULT_OK && pending != null) {
            viewModel.onPendingAppPasswordVerified(pending)
        } else {
            viewModel.onPendingAppPasswordDismissed()
        }
    }

    val accent = config.selectedCharacter.accentColor
    val clay = LocalClayPalette.current

    val openAccessibility = {
        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    val requestMicOnly = {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.READ_CONTACTS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionLauncher.launch(perms)
    }

    val launchPhonePasswordForSecurity = {
        val intent = viewModel.securityManager.createPhonePasswordIntent(
            title = "Unlock Aura Security",
            description = "Confirm your phone password to modify voiceprint and APK controls."
        )
        if (intent != null) {
            securityPasswordLauncher.launch(intent)
        } else {
            viewModel.unlockSecurityGate()
        }
    }

    // If voice command requested a phone-password-locked APK, show confirmation dialog
    pendingProtectedApp?.let { lockedApp ->
        AlertDialog(
            onDismissRequest = { viewModel.onPendingAppPasswordDismissed() },
            title = { Text("Phone Password Required") },
            text = {
                Text("Aura paused launching ${lockedApp.displayName} because Phone Password protection is enabled for this APK.")
            },
            confirmButton = {
                TextButton(onClick = {
                    val intent = viewModel.securityManager.createPhonePasswordIntent(
                        title = "Start ${lockedApp.displayName}",
                        description = "Verify your phone password to let Aura open ${lockedApp.displayName}."
                    )
                    if (intent != null) {
                        protectedAppPasswordLauncher.launch(intent)
                    } else {
                        viewModel.onPendingAppPasswordVerified(lockedApp)
                    }
                }) {
                    Text("Verify & Start")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.onPendingAppPasswordDismissed() }) {
                    Text("Cancel")
                }
            }
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        clay.canvas,
                        config.selectedCharacter.softSurfaceColor.copy(alpha = if (clay.isDark) 0.10f else 0.55f),
                        clay.canvas
                    )
                )
            )
    ) {
        val useRail = maxWidth >= 640.dp

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Meo",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(accent.copy(alpha = 0.16f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "Aura • ${config.brainLanguage.nativeLabel}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = accent
                                )
                            }
                        }
                    }
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = clay.surfaceElevated.copy(alpha = 0.94f),
                        tonalElevation = 8.dp
                    ) {
                        MeoTab.entries.forEachIndexed { idx, tab ->
                            val selected = selectedTab == idx
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectedTab = idx },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.title
                                    )
                                },
                                label = { Text(tab.title, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = accent,
                                    selectedTextColor = accent,
                                    indicatorColor = accent.copy(alpha = 0.15f)
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = clay.surfaceElevated.copy(alpha = 0.88f),
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        MeoTab.entries.forEachIndexed { idx, tab ->
                            val selected = selectedTab == idx
                            NavigationRailItem(
                                selected = selected,
                                onClick = { selectedTab = idx },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.title,
                                        modifier = Modifier.size(24.dp)
                                    )
                                },
                                label = { Text(tab.title) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .widthIn(max = 720.dp)
                            .fillMaxWidth()
                    ) {
                        when (selectedTab) {
                            0 -> HomeScreen(
                                config = config,
                                brain = brain,
                                serviceStatus = serviceStatus,
                                permissions = permissions,
                                onToggleService = viewModel::toggleVoiceService,
                                onToggleWakeSleep = viewModel::triggerManualWakeOrSleep,
                                onSelectLanguage = viewModel::setBrainLanguage,
                                onSubmitCommand = viewModel::submitTextCommand,
                                onTestHinataVoice = { viewModel.testVoiceProfile(config.voiceProfile) },
                                onRequestMicPermission = requestMicOnly,
                                onOpenAccessibilitySettings = openAccessibility,
                                onNavigateTab = { selectedTab = it }
                            )

                            1 -> CharacterOverlayScreen(
                                config = config,
                                onSelectCharacter = viewModel::selectCharacter,
                                onSelectVoiceProfile = viewModel::selectVoiceProfile,
                                onToggleVoiceReply = viewModel::setVoiceReplyEnabled,
                                onTestVoiceProfile = viewModel::testVoiceProfile,
                                onSaveWakeName = viewModel::updateWakeName,
                                onToggleOverlayWhileSleeping = viewModel::setOverlayWhileSleeping,
                                onOverlayOpacityChange = viewModel::setOverlayOpacity,
                                onToggleOverlayClickThrough = viewModel::setOverlayClickThrough,
                                onOpenAccessibilitySettings = openAccessibility
                            )

                            2 -> AppControlScreen(
                                config = config,
                                installedApks = installedApks,
                                isLoadingApks = isLoadingApks,
                                onImportApkFile = {
                                    apkPickerLauncher.launch(
                                        arrayOf("application/vnd.android.package-archive", "*/*")
                                    )
                                },
                                onAddManualPackage = viewModel::addManualPackage,
                                onRefreshApks = viewModel::loadInstalledApks,
                                onToggleControlledApk = viewModel::toggleControlledApk,
                                onToggleAppPasswordLock = viewModel::toggleAppPhonePasswordLock,
                                onUpdateVoiceAlias = viewModel::updateAppVoiceAlias,
                                onRemoveControlledApp = viewModel::removeControlledApp,
                                onStartApk = viewModel::startApkDirectly
                            )

                            3 -> SecurityScreen(
                                config = config,
                                enrollment = enrollment,
                                permissions = permissions,
                                isSecurityUnlocked = isSecurityUnlocked,
                                onRequestPhonePasswordUnlock = launchPhonePasswordForSecurity,
                                onVerifyAppPin = viewModel::verifyAppPin,
                                onSaveAppPin = viewModel::saveAppPin,
                                onLockSecurityNow = viewModel::lockSecurityGate,
                                onToggleRequirePhonePassword = viewModel::setRequirePhonePasswordForSecurity,
                                onToggleRequireOwnerVoice = viewModel::setRequireOwnerVoice,
                                onThresholdChange = viewModel::setVoiceprintThreshold,
                                onRecordNextSample = viewModel::recordNextVoiceSample,
                                onVerifyVoiceNow = viewModel::verifyVoiceSampleNow,
                                onClearVoiceprint = viewModel::clearVoiceprint
                            )
                        }
                    }
                }
            }
        }
    }
}
