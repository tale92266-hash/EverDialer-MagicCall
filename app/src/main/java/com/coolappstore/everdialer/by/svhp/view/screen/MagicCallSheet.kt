/*
 * Ever Dialer - Magic Call (Outgoing).
 *
 * Copyright (C) 2026 Hari Prabhu and Ever Dialer contributors
 * (https://github.com/hari161008/Ever-Dialer)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * The Magic Call option sheet. Deliberately NOT the "Fake Call" sheet:
 * this one starts an instant OUTGOING simulated call (no schedule, no
 * Telecom), while FakeCallAddSheet schedules an INCOMING one.
 *
 * v14.2.1 dismiss fix (Sam's order — the freeze): Back and outside-tap
 * now dismiss the sheet properly via onDismissRequest = onDismiss, the
 * same pattern every other sheet in the app uses (CallActivity's
 * AddPersonSheet, DialPadScreen). The old code passed a no-op
 * onDismissRequest, so a Back press hid the sheet internally but the
 * parent state was never cleared — the sheet's Dialog window stayed
 * mounted on top of the app, invisible, swallowing every touch
 * (including Back), and the Magic button could never open it again.
 * Dismissing the sheet places no call — only tapping a row starts
 * anything — so dismiss-on-back/scrim is safe here.
 */

package com.coolappstore.everdialer.by.svhp.view.screen

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.coolappstore.everdialer.by.svhp.controller.util.DefaultDialerManager
import com.coolappstore.everdialer.by.svhp.controller.util.MagicCallEngine
import com.coolappstore.everdialer.by.svhp.controller.util.MagicCallOption
import com.coolappstore.everdialer.by.svhp.controller.util.MagicCallTarget
import com.coolappstore.everdialer.by.svhp.controller.util.PreferenceManager
import com.coolappstore.everdialer.by.svhp.controller.util.getOrderedSimAccounts
import com.coolappstore.everdialer.by.svhp.liquidglass.LocalLiquidGlassBackdrop
import com.coolappstore.everdialer.by.svhp.view.components.GlassAlertDialog
import com.coolappstore.everdialer.by.svhp.view.components.liquidGlassSurface
import com.coolappstore.everdialer.by.svhp.view.components.rememberLiquidGlassTestEffects
import org.koin.compose.koinInject

private data class MagicSheetRow(
    val option: MagicCallOption,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val highlighted: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MagicCallSheet(
    number: String,
    displayName: String?,
    photoUri: String?,
    onDismiss: () -> Unit,
    onGenuineCall: (String) -> Unit,
    onStartMagicCall: (MagicCallTarget, Int) -> Unit
) {
    val context = LocalContext.current
    val prefs = koinInject<PreferenceManager>()

    // v14.2.5 Liquid Glass TEST: the sheet refracts the dialpad behind
    // it through the global MainActivity backdrop (same mechanism as
    // the BottomBar pill). Frost surface is theme-aware (surface colour
    // at 50% alpha) so rows stay readable; the sheet container itself
    // goes transparent when glass is on, solid otherwise.
    val settingsVer by prefs.settingsChanged.collectAsState()
    val sheetGlassOn = remember(settingsVer) {
        prefs.getBoolean(PreferenceManager.KEY_LIQUID_GLASS, false)
    } && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val sheetBackdrop = LocalLiquidGlassBackdrop.current
    val useSheetGlass = sheetGlassOn && sheetBackdrop != null
    val sheetGlassConfig = remember(settingsVer) {
        prefs.getLiquidGlassConfig(PreferenceManager.KEY_LG_MAGIC_SHEET)
    }
    // v14.2.11: isolation test flags (Blur / Highlight / Lens).
    val lgTest = rememberLiquidGlassTestEffects()
    val sheetFrostColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f)

    var pendingOption by remember { mutableStateOf<MagicCallOption?>(null) }
    var showDefaultDialerPrompt by remember { mutableStateOf(false) }

    // v14.2.3 (Sam's order): SIM chooser in the sheet. SIM 1 / SIM 2 chips
    // from Ever's own getOrderedSimAccounts (SIM colour + badge); a
    // single-SIM phone shows one chip. The saved choice (KEY_MAGIC_CALL_SIM)
    // is pre-selected when the sheet opens; tapping a chip changes AND
    // persists it immediately, so it sticks for the next fake call too.
    // KEY_DEFAULT_SIM is never touched by this.
    val simAccounts = remember {
        try {
            getOrderedSimAccounts(context).filter { it.slotIndex in 0..1 }
        } catch (_: Exception) {
            emptyList()
        }
    }
    var selectedSimSlot by remember {
        mutableStateOf(
            run {
                val saved = try {
                    prefs.getInt(PreferenceManager.KEY_MAGIC_CALL_SIM, -1)
                } catch (_: Exception) {
                    -1
                }
                if (saved >= 0 && simAccounts.any { it.slotIndex == saved }) saved
                else try {
                    MagicCallEngine.resolveTarget(context, prefs, number, displayName, photoUri).simSlot
                } catch (_: Exception) {
                    simAccounts.firstOrNull()?.slotIndex ?: 0
                }
            }
        )
    }

    // The tail of every pick path: resolve duration + target (with the
    // sheet's chosen SIM) and start. Shared by pick(), the role-result
    // callback and the "Continue without log" button so the three can
    // never drift apart.
    fun startPicked(option: MagicCallOption) {
        if (option == MagicCallOption.GENUINE) {
            onDismiss()
            onGenuineCall(number)
            return
        }
        val duration = MagicCallEngine.resolveDuration(prefs, option)
        val target = MagicCallEngine.resolveTarget(
            context, prefs, number, displayName, photoUri,
            simSlotOverride = selectedSimSlot
        )
        onDismiss()
        onStartMagicCall(target, duration)
    }

    fun needsDefaultDialerPrompt(): Boolean {
        return !DefaultDialerManager.isDefaultDialer(context) &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALL_LOG) !=
            PackageManager.PERMISSION_GRANTED
    }

    fun continuePick(option: MagicCallOption) {
        if (option == MagicCallOption.GENUINE) {
            startPicked(option)
            return
        }
        if (needsDefaultDialerPrompt()) {
            pendingOption = option
            showDefaultDialerPrompt = true
            return
        }
        startPicked(option)
    }

    // v14.2.3: Android 13+ needs runtime POST_NOTIFICATIONS, and the
    // notification was only ever requested in MainActivity's bulk
    // permission request — deny/skip there and notify() silently showed
    // nothing. Ask here, at Magic Call start, and proceed either way
    // (the foreground service's notification is shown even when the
    // permission is denied). Asked once per sheet open so a denial does
    // not loop.
    var notifAsked by remember { mutableStateOf(false) }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        val option = pendingOption
        pendingOption = null
        if (option != null) continuePick(option)
    }

    val roleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        // Role request answered — if Ever Dialer is now the default dialer,
        // continue with the option the user had picked; otherwise the call
        // still starts, it just will not be written to the call log.
        val option = pendingOption
        pendingOption = null
        showDefaultDialerPrompt = false
        if (option != null) startPicked(option)
    }

    fun pick(option: MagicCallOption) {
        if (option == MagicCallOption.GENUINE) {
            continuePick(option)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifAsked &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifAsked = true
            pendingOption = option
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        continuePick(option)
    }

    // v14.2.1 (Sam's order): Smart Random is FIRST, and the 2 Minute option
    // is removed entirely — no "2 Minute Magic Call" row any more.
    val rows = listOf(
        MagicSheetRow(
            MagicCallOption.SMART_RANDOM,
            "Smart Random",
            "Mixes short, medium and long calls so no pattern shows",
            Icons.Default.Casino,
            highlighted = true
        ),
        MagicSheetRow(
            MagicCallOption.GENUINE,
            "Genuine Call",
            "Place a real call with the default SIM",
            Icons.Default.Call
        ),
        MagicSheetRow(
            MagicCallOption.SEC_15,
            "15 Sec Call",
            "Random duration between 1 and 15 seconds",
            Icons.Default.Timer
        ),
        MagicSheetRow(
            MagicCallOption.SEC_30,
            "30 Sec Call",
            "Random duration between 16 and 30 seconds",
            Icons.Default.Timer
        ),
        MagicSheetRow(
            MagicCallOption.SEC_45,
            "45 Sec Call",
            "Random duration between 31 and 46 seconds",
            Icons.Default.Timer
        ),
        MagicSheetRow(
            MagicCallOption.MIN_90,
            "1 Min 30 Sec Call",
            "Random duration between 61 and 89 seconds",
            Icons.Default.Timer
        )
    )

    // v14.2.1 freeze fix: Back / outside-tap MUST dismiss the sheet and
    // clear the parent state (onDismiss), so the sheet's Dialog window is
    // removed from the composition. The old no-op onDismissRequest left a
    // hidden Dialog mounted on top of the app that swallowed every touch,
    // including Back, and made the Magic button dead on the next tap.
    // skipPartiallyExpanded matches every other sheet in the app.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        // v14.2.5: glass sheet — transparent container so the refracted
        // backdrop shows; the frost layer is painted by liquidGlassSurface
        // below. ModalBottomSheet's own slide-up spring animation is
        // kept (spec: slide-up spring + fade, drag-to-dismiss intact).
        containerColor = if (useSheetGlass) Color.Transparent
        else MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassSurface(
                    backdrop = sheetBackdrop,
                    shape = { RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp) },
                    config = sheetGlassConfig,
                    enabled = useSheetGlass,
                    surfaceColor = if (useSheetGlass) sheetFrostColor else null,
                    test = lgTest
                )
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.AutoFixHigh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Magic Call",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Simulated outgoing call — no real call is placed",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = displayName?.takeIf { it.isNotBlank() } ?: number,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            if (!displayName.isNullOrBlank()) {
                Text(
                    text = number,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // v14.2.3 (Sam's order): SIM chooser — the SIM the fake call is
            // shown/logged with. Tapping a chip selects AND persists it
            // (KEY_MAGIC_CALL_SIM) immediately; the sheet reopens with that
            // choice pre-selected, and it never changes the global default SIM.
            if (simAccounts.isNotEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "SIM",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    simAccounts.forEach { account ->
                        val selected = selectedSimSlot == account.slotIndex
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(16.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = if (selected) BorderStroke(
                                1.5.dp,
                                MaterialTheme.colorScheme.primary
                            ) else null,
                            onClick = {
                                selectedSimSlot = account.slotIndex
                                try {
                                    prefs.setInt(
                                        PreferenceManager.KEY_MAGIC_CALL_SIM,
                                        account.slotIndex
                                    )
                                } catch (_: Exception) {
                                }
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SimCardIconWithNumber(
                                    simSlotNumber = "${account.slotIndex + 1}",
                                    tint = Color(account.colorInt),
                                    isLarge = false
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = account.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (selected) {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = "Selected SIM",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            rows.forEach { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (row.highlighted) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                            else MaterialTheme.colorScheme.surfaceContainerLow
                        )
                        .clickable { pick(row.option) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        row.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = row.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = row.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                TextButton(onClick = onDismiss) {
                    Text(text = "Cancel", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }

    if (showDefaultDialerPrompt) {
        // v14.2.5: glass + new popup animation (scale 0.92→1 spring +
        // fade in, scale 0.96 + fade out) via the shared wrapper.
        GlassAlertDialog(
            onDismissRequest = { showDefaultDialerPrompt = false; pendingOption = null },
            title = { Text(text = "Save this call to the call log?") },
            text = {
                Text(
                    text = "A Magic Call is only written to the call log when SmartDialer Pro is the " +
                        "default dialer (or has call log permission). You can still start the " +
                        "call now — it just will not appear in the call log."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    DefaultDialerManager.requestDefaultDialer(roleLauncher, context)
                }) {
                    Text(text = "Set as default dialer")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    val option = pendingOption
                    pendingOption = null
                    showDefaultDialerPrompt = false
                    if (option != null) startPicked(option)
                }) {
                    Text(text = "Continue without log")
                }
            }
        )
    }
}
