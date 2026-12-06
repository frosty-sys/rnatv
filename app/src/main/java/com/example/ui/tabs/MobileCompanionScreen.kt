package com.example.ui.tabs

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.ui.theme.BodyFontFamily
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.DisplayFontFamily
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.MonoFontFamily
import com.example.ui.tv.RnaControllerNetworkBridge
import com.example.ui.tv.TvPerformanceMode

private const val MOBILE_CONTROLLER_PREFS = "rna_controller_prefs"
private const val MOBILE_PREF_XBOX_PPSSPP = "rna_xbox_ppsspp_mode_v1"

private val MobileCanvas = Color(0xFF070A12)
private val MobileSurface = Color(0xFF0E1320)
private val MobileSurfaceElevated = Color(0xFF141B2D)
private val MobileBorder = Color(0x1EFFFFFF)
private val MobileTextPrimary = Color(0xFFF8FAFC)
private val MobileTextSecondary = Color(0xFF8B98B1)
private val MobileTextMuted = Color(0xFF5D6B82)

/**
 * Purpose-built Mobile Companion UI:
 * Clean, calm, typography-first layout with ONLY 2 tabs:
 * 1. Home — Prominent "Launch TV Remote" button + paired TV status card
 * 2. Settings — Remote identity, controller defaults, Performance/Ultra modes, theme, and version
 */
@Composable
fun MobileCompanionScreen(
    isDarkTheme: Boolean,
    onToggleDarkTheme: () -> Unit,
    onOpenTvLauncherMode: () -> Unit
) {
    val context = LocalContext.current
    val controllerPrefs = remember {
        context.getSharedPreferences(MOBILE_CONTROLLER_PREFS, Context.MODE_PRIVATE)
    }

    var activeTab by remember { mutableIntStateOf(0) } // 0 = Home, 1 = Settings
    var showRemoteModal by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }

    val isConnected by RnaControllerNetworkBridge.phoneConnectedState.collectAsState()
    val statusMsg by RnaControllerNetworkBridge.phoneConnectionStatusMessage.collectAsState()
    var savedTvIp by remember {
        mutableStateOf(RnaControllerNetworkBridge.getSavedTvIp(controllerPrefs).orEmpty())
    }
    var controllerName by remember {
        mutableStateOf(RnaControllerNetworkBridge.getSavedPhoneControllerName(context))
    }
    var ppssppDefault by remember {
        mutableStateOf(controllerPrefs.getBoolean(MOBILE_PREF_XBOX_PPSSPP, false))
    }
    var pspLayoutDefault by remember {
        mutableStateOf(controllerPrefs.getBoolean(RnaControllerNetworkBridge.PREF_PSP_LAYOUT_ACTIVE, false))
    }
    var joystickSensitivity by remember {
        mutableFloatStateOf(RnaControllerNetworkBridge.getSavedJoystickSensitivity(controllerPrefs))
    }
    var perfModeEnabled by remember { mutableStateOf(TvPerformanceMode.isEnabled) }

    BackHandler(enabled = activeTab != 0) {
        activeTab = 0
    }

    Scaffold(
        containerColor = MobileCanvas,
        topBar = {
            MobileCompanionTopBar(
                isConnected = isConnected,
                savedTvIp = savedTvIp
            )
        },
        bottomBar = {
            MobileCompanionBottomBar(
                activeTab = activeTab,
                onSelectTab = { activeTab = it }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (activeTab == 0) {
                MobileHomeTab(
                    isConnected = isConnected,
                    statusMessage = statusMsg,
                    savedTvIp = savedTvIp,
                    controllerName = controllerName,
                    onLaunchRemote = { showRemoteModal = true },
                    onEditName = { showRenameDialog = true },
                    onDisconnect = {
                        RnaControllerNetworkBridge.disconnectPhoneFromTv()
                        Toast.makeText(context, "Disconnected from TV", Toast.LENGTH_SHORT).show()
                    }
                )
            } else {
                MobileSettingsTab(
                    controllerName = controllerName,
                    savedTvIp = savedTvIp,
                    ppssppDefault = ppssppDefault,
                    pspLayoutDefault = pspLayoutDefault,
                    joystickSensitivity = joystickSensitivity,
                    perfModeEnabled = perfModeEnabled,
                    isDarkTheme = isDarkTheme,
                    onEditName = { showRenameDialog = true },
                    onForgetTv = {
                        RnaControllerNetworkBridge.disconnectPhoneFromTv()
                        RnaControllerNetworkBridge.saveLastTvIp(controllerPrefs, "")
                        savedTvIp = ""
                        Toast.makeText(context, "Cleared saved TV pairing", Toast.LENGTH_SHORT).show()
                    },
                    onTogglePpsspp = { next ->
                        ppssppDefault = next
                        controllerPrefs.edit().putBoolean(MOBILE_PREF_XBOX_PPSSPP, next).apply()
                        if (!next) {
                            pspLayoutDefault = false
                            controllerPrefs.edit().putBoolean(RnaControllerNetworkBridge.PREF_PSP_LAYOUT_ACTIVE, false).apply()
                        }
                    },
                    onTogglePspLayout = { next ->
                        pspLayoutDefault = next
                        if (next && !ppssppDefault) {
                            ppssppDefault = true
                            controllerPrefs.edit().putBoolean(MOBILE_PREF_XBOX_PPSSPP, true).apply()
                        }
                        controllerPrefs.edit().putBoolean(RnaControllerNetworkBridge.PREF_PSP_LAYOUT_ACTIVE, next).apply()
                    },
                    onChangeJoystickSensitivity = { next ->
                        val stepped = ((next * 10f).toInt() / 10f).coerceIn(0.4f, 2.0f)
                        joystickSensitivity = stepped
                        RnaControllerNetworkBridge.saveJoystickSensitivity(controllerPrefs, stepped)
                    },
                    onTogglePerfMode = { next ->
                        perfModeEnabled = next
                        TvPerformanceMode.setPerformanceMode(context, next)
                    },
                    onToggleDarkTheme = onToggleDarkTheme,
                    onOpenTvLauncherMode = onOpenTvLauncherMode
                )
            }
        }
    }

    if (showRemoteModal) {
        RnaPhoneControllerModal(
            onDismiss = {
                showRemoteModal = false
                savedTvIp = RnaControllerNetworkBridge.getSavedTvIp(controllerPrefs).orEmpty()
                controllerName = RnaControllerNetworkBridge.getSavedPhoneControllerName(context)
                ppssppDefault = controllerPrefs.getBoolean(MOBILE_PREF_XBOX_PPSSPP, false)
                pspLayoutDefault = controllerPrefs.getBoolean(RnaControllerNetworkBridge.PREF_PSP_LAYOUT_ACTIVE, false)
                joystickSensitivity = RnaControllerNetworkBridge.getSavedJoystickSensitivity(controllerPrefs)
            }
        )
    }

    if (showRenameDialog) {
        var draftName by remember(controllerName) { mutableStateOf(controllerName) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = MobileSurface,
            titleContentColor = MobileTextPrimary,
            textContentColor = MobileTextSecondary,
            shape = RoundedCornerShape(22.dp),
            title = {
                Text(
                    text = "Device Name",
                    fontFamily = DisplayFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                )
            },
            text = {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it.take(28) },
                    singleLine = true,
                    placeholder = { Text("Phone Remote", color = MobileTextMuted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = MobileTextPrimary,
                        unfocusedTextColor = MobileTextPrimary,
                        focusedBorderColor = CyanPrimary,
                        unfocusedBorderColor = MobileBorder,
                        cursorColor = CyanPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("mobile_rename_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleaned = draftName.trim().ifBlank { "RNA Remote" }
                        RnaControllerNetworkBridge.savePhoneControllerName(controllerPrefs, cleaned)
                        controllerName = cleaned
                        showRenameDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanPrimary,
                        contentColor = MobileCanvas
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("mobile_rename_save_btn")
                ) {
                    Text("Save", fontFamily = BodyFontFamily, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Cancel", color = MobileTextSecondary, fontFamily = BodyFontFamily)
                }
            }
        )
    }
}

@Composable
private fun MobileCompanionTopBar(
    isConnected: Boolean,
    savedTvIp: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MobileSurfaceElevated,
                border = BorderStroke(1.dp, MobileBorder),
                modifier = Modifier.size(36.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_launcher_foreground_img),
                    contentDescription = "RNA. TV",
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                )
            }
            Text(
                text = "RNA.",
                color = MobileTextPrimary,
                fontFamily = DisplayFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                letterSpacing = (-0.5).sp
            )
        }

        Surface(
            shape = RoundedCornerShape(50),
            color = MobileSurface,
            border = BorderStroke(
                1.dp,
                if (isConnected) EmeraldSuccess.copy(alpha = 0.45f) else MobileBorder
            )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (isConnected) EmeraldSuccess else MobileTextMuted)
                )
                Text(
                    text = when {
                        isConnected -> "CONNECTED"
                        savedTvIp.isNotBlank() -> "PAIRED"
                        else -> "STANDBY"
                    },
                    color = if (isConnected) EmeraldSuccess else MobileTextSecondary,
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.5.sp,
                    letterSpacing = 1.sp
                )
            }
        }
    }
}

@Composable
private fun MobileHomeTab(
    isConnected: Boolean,
    statusMessage: String,
    savedTvIp: String,
    controllerName: String,
    onLaunchRemote: () -> Unit,
    onEditName: () -> Unit,
    onDisconnect: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // Editorial Headline
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "TV Companion",
                    color = MobileTextPrimary,
                    fontFamily = DisplayFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 34.sp,
                    lineHeight = 38.sp,
                    letterSpacing = (-0.9).sp
                )
                Text(
                    text = when {
                        isConnected && savedTvIp.isNotBlank() -> "Live session on $savedTvIp"
                        isConnected -> statusMessage.ifBlank { "Connected to your RNA. TV" }
                        savedTvIp.isNotBlank() -> "Saved TV · $savedTvIp"
                        else -> "Control your TV and play in Xbox or PPSSPP mode"
                    },
                    color = MobileTextSecondary,
                    fontFamily = BodyFontFamily,
                    fontSize = 14.5.sp,
                    lineHeight = 20.sp
                )
            }

            // Primary Hero Launch Remote Card
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MobileSurface,
                border = BorderStroke(1.dp, MobileBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(MobileSurfaceElevated),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.SettingsRemote,
                                contentDescription = null,
                                tint = CyanPrimary,
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MobileCapabilityTag("REMOTE")
                            MobileCapabilityTag("GAMEPAD")
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Wireless Remote & Controller",
                            color = MobileTextPrimary,
                            fontFamily = DisplayFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 21.sp,
                            letterSpacing = (-0.3).sp
                        )
                        Text(
                            text = "Navigate your TV, adjust volume, launch apps, or rotate to landscape for Xbox and PPSSPP gameplay.",
                            color = MobileTextSecondary,
                            fontFamily = BodyFontFamily,
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp
                        )
                    }

                    Button(
                        onClick = onLaunchRemote,
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CyanPrimary,
                            contentColor = MobileCanvas
                        ),
                        contentPadding = PaddingValues(vertical = 16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("mobile_launch_remote_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SettingsRemote,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = if (isConnected) "Open Active Remote" else "Launch TV Remote",
                            fontFamily = DisplayFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            letterSpacing = (-0.2).sp
                        )
                    }
                }
            }

            // Secondary Device Status Card
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MobileSurface,
                border = BorderStroke(1.dp, MobileBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MobileSurfaceElevated),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Wifi,
                                contentDescription = null,
                                tint = if (isConnected) EmeraldSuccess else MobileTextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = controllerName,
                                color = MobileTextPrimary,
                                fontFamily = BodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (savedTvIp.isNotBlank()) savedTvIp else "Not paired yet",
                                color = MobileTextMuted,
                                fontFamily = MonoFontFamily,
                                fontSize = 11.5.sp
                            )
                        }
                    }

                    if (isConnected) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MobileSurfaceElevated,
                            border = BorderStroke(1.dp, MobileBorder),
                            modifier = Modifier
                                .clickable { onDisconnect() }
                                .testTag("mobile_disconnect_tv_btn")
                        ) {
                            Text(
                                text = "Disconnect",
                                color = Color(0xFFF87171),
                                fontFamily = BodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MobileSurfaceElevated,
                            border = BorderStroke(1.dp, MobileBorder),
                            modifier = Modifier
                                .clickable { onEditName() }
                                .testTag("mobile_edit_device_name_btn")
                        ) {
                            Text(
                                text = "Rename",
                                color = MobileTextSecondary,
                                fontFamily = BodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun MobileCapabilityTag(label: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MobileSurfaceElevated,
        border = BorderStroke(1.dp, MobileBorder)
    ) {
        Text(
            text = label,
            color = MobileTextSecondary,
            fontFamily = MonoFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 10.sp,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun MobileSettingsTab(
    controllerName: String,
    savedTvIp: String,
    ppssppDefault: Boolean,
    pspLayoutDefault: Boolean,
    joystickSensitivity: Float,
    perfModeEnabled: Boolean,
    isDarkTheme: Boolean,
    onEditName: () -> Unit,
    onForgetTv: () -> Unit,
    onTogglePpsspp: (Boolean) -> Unit,
    onTogglePspLayout: (Boolean) -> Unit,
    onChangeJoystickSensitivity: (Float) -> Unit,
    onTogglePerfMode: (Boolean) -> Unit,
    onToggleDarkTheme: () -> Unit,
    onOpenTvLauncherMode: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("mobile_settings_list"),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Settings",
                    color = MobileTextPrimary,
                    fontFamily = DisplayFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 32.sp,
                    letterSpacing = (-0.8).sp
                )
                Text(
                    text = "Remote preferences, joystick sensitivity, and companion controls",
                    color = MobileTextSecondary,
                    fontFamily = BodyFontFamily,
                    fontSize = 14.sp
                )
            }
        }

        // Section 1: Remote & Controller
        item {
            MobileSettingsSection(title = "REMOTE & CONTROLLER") {
                MobileSettingsActionRow(
                    icon = Icons.Default.Edit,
                    title = "Controller Name",
                    value = controllerName,
                    onClick = onEditName,
                    testTag = "mobile_settings_rename_row"
                )
                HorizontalDivider(color = MobileBorder, thickness = 1.dp)
                MobileSettingsToggleRow(
                    icon = Icons.Default.SportsEsports,
                    title = "PPSSPP Button Mapping",
                    subtitle = "Enable PPSSPP keymap automatically in controller mode",
                    checked = ppssppDefault,
                    onCheckedChange = onTogglePpsspp,
                    testTag = "mobile_settings_ppsspp_toggle"
                )
                HorizontalDivider(color = MobileBorder, thickness = 1.dp)
                MobileSettingsToggleRow(
                    icon = Icons.Default.Gamepad,
                    title = "PSP Handheld Deck Layout",
                    subtitle = "Start in the clean no-screen PSP layout instead of Xbox",
                    checked = pspLayoutDefault,
                    onCheckedChange = onTogglePspLayout,
                    testTag = "mobile_settings_psp_layout_toggle"
                )
                HorizontalDivider(color = MobileBorder, thickness = 1.dp)
                // Customizable Default Joystick Sensitivity Slider (0.4x – 2.0x)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                        .testTag("mobile_settings_joystick_sensitivity_section"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = null,
                                tint = CyanPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Joystick Sensitivity",
                                    color = MobileTextPrimary,
                                    fontFamily = BodyFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 15.sp
                                )
                                Text(
                                    text = "Controls Xbox sticks and PSP analog nub speed",
                                    color = MobileTextSecondary,
                                    fontFamily = BodyFontFamily,
                                    fontSize = 12.sp
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MobileSurfaceElevated,
                                border = BorderStroke(1.dp, MobileBorder)
                            ) {
                                Text(
                                    text = String.format(java.util.Locale.US, "%.1fx", joystickSensitivity),
                                    color = CyanPrimary,
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            if (kotlin.math.abs(joystickSensitivity - 1.0f) > 0.04f) {
                                Text(
                                    text = "Reset",
                                    color = MobileTextSecondary,
                                    fontFamily = BodyFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .clickable { onChangeJoystickSensitivity(1.0f) }
                                        .padding(horizontal = 4.dp, vertical = 4.dp)
                                        .testTag("mobile_settings_joystick_reset_btn")
                                )
                            }
                        }
                    }

                    Slider(
                        value = joystickSensitivity,
                        onValueChange = onChangeJoystickSensitivity,
                        valueRange = 0.4f..2.0f,
                        steps = 15,
                        colors = SliderDefaults.colors(
                            thumbColor = CyanPrimary,
                            activeTrackColor = CyanPrimary,
                            inactiveTrackColor = MobileSurfaceElevated
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mobile_settings_joystick_sensitivity_slider")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "0.4x Precise",
                            color = MobileTextMuted,
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp
                        )
                        Text(
                            text = "1.0x Balanced",
                            color = MobileTextMuted,
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp
                        )
                        Text(
                            text = "2.0x Fast",
                            color = MobileTextMuted,
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp
                        )
                    }
                }
                if (savedTvIp.isNotBlank()) {
                    HorizontalDivider(color = MobileBorder, thickness = 1.dp)
                    MobileSettingsActionRow(
                        icon = Icons.Default.LinkOff,
                        title = "Forget Saved TV",
                        value = savedTvIp,
                        accentColor = Color(0xFFF87171),
                        onClick = onForgetTv,
                        testTag = "mobile_settings_forget_tv_row"
                    )
                }
            }
        }

        // Section 2: Performance & Appearance
        item {
            MobileSettingsSection(title = "DISPLAY & PERFORMANCE") {
                MobileSettingsToggleRow(
                    icon = Icons.Default.Speed,
                    title = "Performance",
                    subtitle = "Disable animations",
                    checked = perfModeEnabled,
                    onCheckedChange = onTogglePerfMode,
                    testTag = "mobile_settings_perf_toggle"
                )
                HorizontalDivider(color = MobileBorder, thickness = 1.dp)
                MobileSettingsToggleRow(
                    icon = if (isDarkTheme) Icons.Default.DarkMode else Icons.Default.LightMode,
                    title = "Dark Theme",
                    subtitle = "Obsidian dark workspace surfaces",
                    checked = isDarkTheme,
                    onCheckedChange = { onToggleDarkTheme() },
                    testTag = "mobile_settings_theme_toggle"
                )
            }
        }

        // Section 3: TV Mode & Version
        item {
            MobileSettingsSection(title = "RNA. TV") {
                MobileSettingsActionRow(
                    icon = Icons.Default.Tv,
                    title = "Open TV Launcher Mode",
                    value = "Preview",
                    onClick = onOpenTvLauncherMode,
                    testTag = "mobile_settings_open_tv_mode"
                )
                HorizontalDivider(color = MobileBorder, thickness = 1.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 15.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = MobileTextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Version",
                            color = MobileTextPrimary,
                            fontFamily = BodyFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp
                        )
                    }
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        color = MobileTextSecondary,
                        fontFamily = MonoFontFamily,
                        fontSize = 12.5.sp
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun MobileSettingsSection(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            color = MobileTextMuted,
            fontFamily = MonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            letterSpacing = 1.2.sp,
            modifier = Modifier.padding(start = 4.dp)
        )
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MobileSurface,
            border = BorderStroke(1.dp, MobileBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun MobileSettingsActionRow(
    icon: ImageVector,
    title: String,
    value: String,
    accentColor: Color = MobileTextPrimary,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 15.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (accentColor == MobileTextPrimary) MobileTextSecondary else accentColor,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                color = accentColor,
                fontFamily = BodyFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = value,
                color = MobileTextSecondary,
                fontFamily = MonoFontFamily,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MobileTextMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun MobileSettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 18.dp, vertical = 14.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) CyanPrimary else MobileTextSecondary,
                modifier = Modifier.size(20.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    color = MobileTextPrimary,
                    fontFamily = BodyFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp
                )
                Text(
                    text = subtitle,
                    color = MobileTextSecondary,
                    fontFamily = BodyFontFamily,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MobileCanvas,
                checkedTrackColor = CyanPrimary,
                uncheckedThumbColor = MobileTextSecondary,
                uncheckedTrackColor = MobileSurfaceElevated
            )
        )
    }
}

@Composable
private fun MobileCompanionBottomBar(
    activeTab: Int,
    onSelectTab: (Int) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MobileCanvas)
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MobileSurface,
            border = BorderStroke(1.dp, MobileBorder),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("mobile_bottom_bar")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MobileNavPill(
                    label = "Home",
                    icon = Icons.Default.Home,
                    selected = activeTab == 0,
                    onClick = { onSelectTab(0) },
                    testTag = "nav_tab_home",
                    modifier = Modifier.weight(1f)
                )
                MobileNavPill(
                    label = "Settings",
                    icon = Icons.Default.Settings,
                    selected = activeTab == 1,
                    onClick = { onSelectTab(1) },
                    testTag = "nav_tab_settings",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun MobileNavPill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MobileSurfaceElevated else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, Color(0x28FFFFFF)) else null,
        modifier = modifier
            .height(48.dp)
            .clickable { onClick() }
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) CyanPrimary else MobileTextMuted,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                color = if (selected) MobileTextPrimary else MobileTextSecondary,
                fontFamily = BodyFontFamily,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                fontSize = 14.sp
            )
        }
    }
}
