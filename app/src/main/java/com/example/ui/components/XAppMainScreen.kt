package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BlastEmerald
import com.example.ui.theme.BlastEmeraldBright
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.WarningAmber
import com.example.xapp.XAppHybridController
import com.example.xapp.XAppHybridUiState
import kotlinx.coroutines.launch

@Composable
fun XAppMainScreen(
    state: XAppHybridUiState,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenXApp: () -> Boolean,
    onTogglePaused: () -> Unit,
    onNewRunIdentity: () -> Unit,
    onUpdateConfig: ((XAppHybridUiState) -> XAppHybridUiState) -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val serviceReady = state.isServiceConnected || state.isAccessibilityEnabledInOs

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    BlastEmerald.copy(alpha = 0.14f),
                                    MaterialTheme.colorScheme.surface
                                )
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = BlastEmerald.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, BlastEmeraldBright.copy(alpha = 0.5f)),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.TouchApp,
                                contentDescription = "X Hybrid",
                                tint = BlastEmeraldBright,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "X Hybrid",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Official X App • Auto + Manual",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = "Done: ${state.completedRuns}",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = MonoFontFamily,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                shadowElevation = 8.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onTogglePaused,
                        modifier = Modifier
                            .weight(0.95f)
                            .heightIn(min = 50.dp)
                            .testTag("main_pause_resume_button")
                    ) {
                        Icon(
                            imageVector = if (state.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (state.isPaused) "Resume" else "Pause")
                    }
                    Button(
                        onClick = {
                            if (!serviceReady) {
                                scope.launch {
                                    snackbarHostState.showSnackbar("প্রথমে X Hybrid Helper চালু করুন")
                                }
                            } else {
                                val opened = onOpenXApp()
                                if (!opened) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Official X app পাওয়া যায়নি — Play Store ওপেন হচ্ছে")
                                    }
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = BlastEmerald),
                        modifier = Modifier
                            .weight(1.45f)
                            .heightIn(min = 50.dp)
                            .testTag("main_open_x_app_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (state.isXAppInstalled) "Open Official X" else "Install Official X")
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .align(Alignment.TopCenter)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item(key = "service_status") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (serviceReady && state.isXAppInstalled) {
                            BlastEmerald.copy(alpha = 0.13f)
                        } else {
                            WarningAmber.copy(alpha = 0.14f)
                        },
                        border = BorderStroke(
                            1.dp,
                            if (serviceReady && state.isXAppInstalled) {
                                BlastEmeraldBright.copy(alpha = 0.55f)
                            } else {
                                WarningAmber.copy(alpha = 0.7f)
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (serviceReady && state.isXAppInstalled) {
                                        Icons.Rounded.CheckCircle
                                    } else {
                                        Icons.Rounded.WarningAmber
                                    },
                                    contentDescription = null,
                                    tint = if (serviceReady && state.isXAppInstalled) BlastEmeraldBright else WarningAmber,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = when {
                                            !serviceReady -> "Accessibility Permission দিন"
                                            !state.isXAppInstalled -> "Official X App Install করুন"
                                            else -> "X Hybrid Active"
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = when {
                                            !serviceReady -> "Settings → Accessibility → \"X Hybrid Helper\" চালু করলেই সরাসরি X অ্যাপ ওপেন হবে।"
                                            !state.isXAppInstalled -> "ফোনে অফিসিয়াল X অ্যাপ ইনস্টল নেই। নিচের বাটন থেকে Play Store থেকে ইনস্টল করুন।"
                                            else -> state.statusMessage
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .background(
                                            color = when {
                                                !serviceReady || !state.isXAppInstalled -> WarningAmber
                                                state.isPaused -> Color.Gray
                                                state.waitingForManual -> WarningAmber
                                                else -> BlastEmeraldBright
                                            },
                                            shape = CircleShape
                                        )
                                )
                            }

                            AnimatedVisibility(visible = !serviceReady) {
                                Button(
                                    onClick = onOpenAccessibilitySettings,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = WarningAmber,
                                        contentColor = Color(0xFF1A1200)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("main_enable_accessibility_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AccessibilityNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Enable X Hybrid Helper", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                item(key = "next_identity") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Next Auto Random • Run #${state.runId}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = BlastEmeraldBright,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = state.generatedName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "DOB: ${
                                        XAppHybridController.formatDobDisplay(
                                            state.dobYear,
                                            state.dobMonth,
                                            state.dobDay
                                        )
                                    }",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(
                                onClick = onNewRunIdentity,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("main_new_identity_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "New random Name and DOB",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("New")
                            }
                        }
                    }
                }

                item(key = "manual_options") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = null,
                                    tint = WarningAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Manual Fields (আপনি নিজে বসাবেন)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            HybridOptionRow(
                                title = "Mail Manual",
                                subtitle = "Email / Phone নিজে বসাবেন",
                                checked = state.manualMail,
                                tag = "toggle_manual_mail",
                                onCheckedChange = { v -> onUpdateConfig { it.copy(manualMail = v) } }
                            )
                            HybridOptionRow(
                                title = "Code (OTP) Manual",
                                subtitle = "Verification code নিজে বসাবেন",
                                checked = state.manualOtp,
                                tag = "toggle_manual_otp",
                                onCheckedChange = { v -> onUpdateConfig { it.copy(manualOtp = v) } }
                            )
                            HybridOptionRow(
                                title = "Username Manual",
                                subtitle = "Username নিজে বসাবেন",
                                checked = state.manualUsername,
                                tag = "toggle_manual_username",
                                onCheckedChange = { v -> onUpdateConfig { it.copy(manualUsername = v) } }
                            )
                            HybridOptionRow(
                                title = "Password Manual",
                                subtitle = "Password নিজে বসাবেন",
                                checked = state.manualPassword,
                                tag = "toggle_manual_password",
                                onCheckedChange = { v -> onUpdateConfig { it.copy(manualPassword = v) } }
                            )
                        }
                    }
                }

                item(key = "auto_options") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = BlastEmeraldBright,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Auto Random Steps (বাকি সব অটো)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            HybridOptionRow(
                                title = "Auto Helper Active",
                                subtitle = "X অ্যাপ ওপেন হলেই স্বয়ংক্রিয়ভাবে কাজ করবে",
                                checked = state.isEnabled,
                                tag = "toggle_master_enabled",
                                onCheckedChange = { v -> onUpdateConfig { it.copy(isEnabled = v, isPaused = false) } }
                            )
                            HybridOptionRow(
                                title = "Random Name & DOB (২১+)",
                                subtitle = "র‍্যান্ডম বাংলাদেশি নাম ও প্রাপ্তবয়স্ক জন্মতারিখ",
                                checked = state.autoNameAndDob,
                                tag = "toggle_auto_name_dob",
                                onCheckedChange = { v -> onUpdateConfig { it.copy(autoNameAndDob = v) } }
                            )
                            HybridOptionRow(
                                title = "Human Typing & Typo Fix",
                                subtitle = "মানুষের মতো গতি ও ভুল লিখে সংশোধন",
                                checked = state.humanTypoAndSpeed,
                                tag = "toggle_human_typing",
                                onCheckedChange = { v -> onUpdateConfig { it.copy(humanTypoAndSpeed = v) } }
                            )
                            HybridOptionRow(
                                title = "Use Email Instead",
                                subtitle = "অটো Email ট্যাবে সুইচ করবে",
                                checked = state.autoSwitchToEmailTab,
                                tag = "toggle_use_email",
                                onCheckedChange = { v -> onUpdateConfig { it.copy(autoSwitchToEmailTab = v) } }
                            )
                            HybridOptionRow(
                                title = "Create Account / Customize / Sign up",
                                subtitle = "বাটন ও কনফার্মেশন অটো ট্যাপ করবে",
                                checked = state.autoWelcomeAndButtons && state.autoCustomizeAndSignUp,
                                tag = "toggle_auto_buttons",
                                onCheckedChange = { v ->
                                    onUpdateConfig {
                                        it.copy(autoWelcomeAndButtons = v, autoCustomizeAndSignUp = v)
                                    }
                                }
                            )
                            HybridOptionRow(
                                title = "Onboarding, Topics & Privacy",
                                subtitle = "Photo/Notif স্কিপ, Language, 3 Topics, Follow ও Continue",
                                checked = state.autoOnboardingAndPrivacy,
                                tag = "toggle_auto_onboarding",
                                onCheckedChange = { v -> onUpdateConfig { it.copy(autoOnboardingAndPrivacy = v) } }
                            )
                            HybridOptionRow(
                                title = "Floating Pill",
                                subtitle = "X অ্যাপের উপরে Pause/New কন্ট্রোল পিল দেখাবে",
                                checked = state.showFloatingPill,
                                tag = "toggle_floating_pill",
                                onCheckedChange = { v -> onUpdateConfig { it.copy(showFloatingPill = v) } }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HybridOptionRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}
