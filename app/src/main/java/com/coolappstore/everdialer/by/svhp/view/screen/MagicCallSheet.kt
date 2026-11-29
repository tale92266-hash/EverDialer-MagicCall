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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.coolappstore.everdialer.by.svhp.controller.util.DefaultDialerManager
import com.coolappstore.everdialer.by.svhp.controller.util.MagicCallEngine
import com.coolappstore.everdialer.by.svhp.controller.util.MagicCallOption
import com.coolappstore.everdialer.by.svhp.controller.util.MagicCallTarget
import com.coolappstore.everdialer.by.svhp.controller.util.PreferenceManager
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

    var pendingOption by remember { mutableStateOf<MagicCallOption?>(null) }
    var showDefaultDialerPrompt by remember { mutableStateOf(false) }

    val roleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        // Role request answered — if Ever Dialer is now the default dialer,
        // continue with the option the user had picked; otherwise the call
        // still starts, it just will not be written to the call log.
        val option = pendingOption
        pendingOption = null
        showDefaultDialerPrompt = false
        if (option != null && option != MagicCallOption.GENUINE) {
            val duration = MagicCallEngine.resolveDuration(prefs, option)
            val target = MagicCallEngine.resolveTarget(context, prefs, number, displayName, photoUri)
            onDismiss()
            onStartMagicCall(target, duration)
        } else if (option == MagicCallOption.GENUINE) {
            onDismiss()
            onGenuineCall(number)
        }
    }

    fun needsDefaultDialerPrompt(): Boolean {
        return !DefaultDialerManager.isDefaultDialer(context) &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALL_LOG) !=
            PackageManager.PERMISSION_GRANTED
    }

    fun pick(option: MagicCallOption) {
        if (option == MagicCallOption.GENUINE) {
            onDismiss()
            onGenuineCall(number)
            return
        }
        if (needsDefaultDialerPrompt()) {
            pendingOption = option
            showDefaultDialerPrompt = true
            return
        }
        val duration = MagicCallEngine.resolveDuration(prefs, option)
        val target = MagicCallEngine.resolveTarget(context, prefs, number, displayName, photoUri)
        onDismiss()
        onStartMagicCall(target, duration)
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
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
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
        AlertDialog(
            onDismissRequest = { showDefaultDialerPrompt = false; pendingOption = null },
            title = { Text(text = "Save this call to the call log?") },
            text = {
                Text(
                    text = "A Magic Call is only written to the call log when Ever Dialer is the " +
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
                    if (option != null && option != MagicCallOption.GENUINE) {
                        val duration = MagicCallEngine.resolveDuration(prefs, option)
                        val target = MagicCallEngine.resolveTarget(context, prefs, number, displayName, photoUri)
                        onDismiss()
                        onStartMagicCall(target, duration)
                    }
                }) {
                    Text(text = "Continue without log")
                }
            }
        )
    }
}
