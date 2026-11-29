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
 * Settings for Magic Call — the OUTGOING simulated call. This screen is
 * separate from FakeCallScreen (the INCOMING scheduler): nothing here
 * edits a scheduled fake call, and nothing in FakeCallScreen is reused
 * except the same top-bar / card styling.
 */

package com.coolappstore.everdialer.by.svhp.view.screen.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.PhoneCallback
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.coolappstore.everdialer.by.svhp.controller.util.MagicCallAmbientPreset
import com.coolappstore.everdialer.by.svhp.controller.util.MagicCallLogWriter
import com.coolappstore.everdialer.by.svhp.controller.util.PreferenceManager
import com.coolappstore.everdialer.by.svhp.view.components.RivoExpressiveCard
import com.coolappstore.everdialer.by.svhp.view.components.RivoListItem
import com.coolappstore.everdialer.by.svhp.view.theme.SettingsTransitionStyle
import com.coolappstore.everdialer.by.svhp.view.theme.settingsMotionBlur
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.generated.destinations.FakeCallScreenDestination
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import org.koin.compose.koinInject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Destination<RootGraph>(style = SettingsTransitionStyle::class)
@Composable
fun MagicCallScreen(navigator: DestinationsNavigator) {
    val prefs = koinInject<PreferenceManager>()
    val settingsVer by prefs.settingsChanged.collectAsState()

    val ambient = remember(settingsVer) {
        prefs.getString(PreferenceManager.KEY_MAGIC_CALL_AMBIENT, MagicCallAmbientPreset.TRAFFIC)
            ?: MagicCallAmbientPreset.TRAFFIC
    }
    val inContextMenu = remember(settingsVer) {
        prefs.getBoolean(PreferenceManager.KEY_MAGIC_CALL_IN_CONTEXT_MENU, true)
    }
    val last = remember(settingsVer) { MagicCallLogWriter.loadLast(prefs) }

    Scaffold(
        modifier = Modifier.settingsMotionBlur(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            com.coolappstore.everdialer.by.svhp.view.components.SettingsPillTopAppBar(
                title = "Magic Call",
                onBackClick = { navigator.navigateUp() }
            )
        }
    ) { padding ->
        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .padding(bottom = navBarBottom)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Spacer(modifier = Modifier.height(4.dp)) }

            item {
                RivoExpressiveCard(title = "What is Magic Call?", icon = Icons.Default.AutoFixHigh) {
                    Text(
                        text = "Magic Call starts a simulated OUTGOING call instantly — it looks, " +
                            "rings and behaves like a real outgoing call, but no real call is ever " +
                            "placed and no SIM is used. When it ends, a real entry is written to " +
                            "the call log so it appears in the Calls tab like any other call.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Start it from the dialpad's Magic button, or from the \"Magic Call\" " +
                            "row in a contact / call-log long-press menu.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                RivoExpressiveCard(title = "Ambient sound", icon = Icons.Default.DirectionsCar) {
                    Text(
                        text = "Quiet background sound played while the call is connected.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    ambientRow(
                        preset = MagicCallAmbientPreset.TRAFFIC,
                        selected = ambient,
                        icon = Icons.Default.DirectionsCar,
                        title = "Traffic",
                        subtitle = "Low road rumble (default)",
                        onSelect = { prefs.setString(PreferenceManager.KEY_MAGIC_CALL_AMBIENT, it) }
                    )
                    ambientRow(
                        preset = MagicCallAmbientPreset.AIRPORT,
                        selected = ambient,
                        icon = Icons.Default.Flight,
                        title = "Airport",
                        subtitle = "Terminal crowd murmur",
                        onSelect = { prefs.setString(PreferenceManager.KEY_MAGIC_CALL_AMBIENT, it) }
                    )
                    ambientRow(
                        preset = MagicCallAmbientPreset.OFFICE,
                        selected = ambient,
                        icon = Icons.Default.Business,
                        title = "Office",
                        subtitle = "Very quiet room tone",
                        onSelect = { prefs.setString(PreferenceManager.KEY_MAGIC_CALL_AMBIENT, it) }
                    )
                    ambientRow(
                        preset = MagicCallAmbientPreset.OFF,
                        selected = ambient,
                        icon = Icons.Default.VolumeOff,
                        title = "Off",
                        subtitle = "No background sound",
                        onSelect = { prefs.setString(PreferenceManager.KEY_MAGIC_CALL_AMBIENT, it) }
                    )
                }
            }

            item {
                RivoExpressiveCard(title = "Context menus", icon = Icons.Default.PhoneCallback) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Show Magic Call in context menus",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Adds a \"Magic Call\" row to the Favourites, Call Logs and Contacts long-press menus",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = inContextMenu,
                            onCheckedChange = {
                                prefs.setBoolean(PreferenceManager.KEY_MAGIC_CALL_IN_CONTEXT_MENU, it)
                            }
                        )
                    }
                }
            }

            item {
                RivoExpressiveCard(title = "Last Magic Call", icon = Icons.Default.AutoFixHigh) {
                    if (last == null) {
                        Text(
                            text = "No Magic Call yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = last.name?.takeIf { it.isNotBlank() } ?: last.number,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = last.number,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val dateText = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
                            .format(Date(last.date))
                        val durationText = if (last.completed) {
                            "Outgoing • ${last.durationSec}s"
                        } else {
                            "Missed (ended early)"
                        }
                        Text(
                            text = "$dateText • $durationText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                RivoExpressiveCard {
                    RivoListItem(
                        headline = "Fake Call Scheduler",
                        supporting = "For scheduled INCOMING calls, open Fake Call",
                        leadingIcon = Icons.Default.PhoneCallback,
                        iconContainerColor = Color(0xFFC62828),
                        trailingIcon = Icons.Default.ChevronRight,
                        onClick = { navigator.navigate(FakeCallScreenDestination) }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun ambientRow(
    preset: String,
    selected: String,
    icon: ImageVector,
    title: String,
    subtitle: String,
    onSelect: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        RadioButton(selected = selected == preset, onClick = { onSelect(preset) })
    }
}
