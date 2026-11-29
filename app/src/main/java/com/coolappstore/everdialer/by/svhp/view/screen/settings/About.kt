package com.coolappstore.everdialer.by.svhp.view.screen.settings

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.coolappstore.everdialer.by.svhp.APP_VERSION
import com.coolappstore.everdialer.by.svhp.R
import com.coolappstore.everdialer.by.svhp.controller.util.PreferenceManager
import com.coolappstore.everdialer.by.svhp.controller.util.openLink
import com.coolappstore.everdialer.by.svhp.feature.AppFeatures
import com.coolappstore.everdialer.by.svhp.view.components.RivoAnimatedSection
import com.coolappstore.everdialer.by.svhp.view.components.RivoExpressiveCard
import com.coolappstore.everdialer.by.svhp.view.components.RivoListItem
import com.coolappstore.everdialer.by.svhp.view.components.RivoSectionHeader
import com.coolappstore.everdialer.by.svhp.view.components.SettingsBackIconButton
import com.coolappstore.everdialer.by.svhp.view.components.SettingsSearchEntryPoint
import com.coolappstore.everdialer.by.svhp.view.components.settingsSearchHighlight
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import org.koin.compose.koinInject

import com.coolappstore.everdialer.by.svhp.view.theme.SettingsTransitionStyle
import com.coolappstore.everdialer.by.svhp.view.theme.settingsMotionBlur

private val ColorBlue     = Color(0xFF2196F3)
private val ColorGreen    = Color(0xFF4CAF50)
private val ColorDeepPurp = Color(0xFF7C4DFF)
private val ColorOrange   = Color(0xFFFF9800)
private val ColorCyan     = Color(0xFF00BCD4)
private val ColorTeal     = Color(0xFF009688)

@OptIn(ExperimentalMaterial3Api::class)
@Destination<RootGraph>(style = SettingsTransitionStyle::class)
@Composable
fun AboutAppScreen(navigator: DestinationsNavigator, highlightKey: String? = null) {
    val context = LocalContext.current
    val prefs = koinInject<PreferenceManager>()

    val selectedAppNameKey = prefs.getString(PreferenceManager.KEY_APP_NAME_PRESET, "default") ?: "default"
    val displayAppName = buildAppNamePresets(context).firstOrNull { it.key == selectedAppNameKey }?.label
        ?.substringBefore(" (Default)")
        ?: com.coolappstore.everdialer.by.svhp.APP_NAME
    var highlightedKey by remember { mutableStateOf(highlightKey) }

    var visible by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (visible) 1f else 0.75f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "logoScale"
    )
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(450),
        label = "logoAlpha"
    )
    LaunchedEffect(Unit) { visible = true }

    Scaffold(
        modifier = Modifier.settingsMotionBlur(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            com.coolappstore.everdialer.by.svhp.view.components.SettingsPillTopAppBar(
                title = "About SmartDialer Pro",
                onBackClick = { navigator.navigateUp() }
            )
        }
    ) { padding ->
        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp + navBarBottom),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SettingsSearchEntryPoint(navigator = navigator)

            // ── Unified Hero Card with Material Expressive Dual-Pane Shape ────
            RivoAnimatedSection(delayMs = 40L) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(32.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shadowElevation = 0.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Top row: Dual-pane header (App Icon on left, Title & Badges on right)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            // Left pane: App Icon with expressive container
                            Surface(
                                shape = RoundedCornerShape(26.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .size(86.dp)
                                    .scale(scale)
                                    .alpha(alpha),
                                shadowElevation = 0.dp
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(R.mipmap.ic_launcher)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = "SmartDialer Pro Icon",
                                        modifier = Modifier.size(68.dp),
                                        contentScale = ContentScale.Fit
                                    )
                                }
                            }

                            // Right pane: Title, Tagline and Badges
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = displayAppName,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Text(
                                    text = "Modern. Fast. Reliable.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Spacer(Modifier.height(4.dp))

                                // Chips row
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Version chip
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.primaryContainer
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Info,
                                                contentDescription = null,
                                                modifier = Modifier.size(13.dp),
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                            Text(
                                                text = "v$APP_VERSION",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                    }

                                    // Open Source badge
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.VerifiedUser,
                                                contentDescription = null,
                                                modifier = Modifier.size(13.dp),
                                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                            Text(
                                                text = "GPL-3.0",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Bottom row: Quick stats row (App Build & License)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AboutStatCard(
                                label = "Installed Build",
                                value = AppFeatures.installedBuildName,
                                icon = Icons.Outlined.PhoneAndroid,
                                modifier = Modifier.weight(1f)
                            )
                            AboutStatCard(
                                label = "License",
                                value = "GNU GPL v3",
                                icon = Icons.Outlined.Code,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // ── Developer & Project Section ────────────────────────────
            RivoAnimatedSection(delayMs = 120L) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    RivoSectionHeader(title = "Developer & Source")
                    RivoExpressiveCard {
                        RivoListItem(
                            headline = "Made By Hari :)",
                            supporting = "Project Lead & Maintainer · Forked & modified from RivoPhoneApp by Grinch_ · GNU GPLv3",
                            leadingIcon = Icons.Outlined.Person,
                            iconContainerColor = ColorBlue,
                            modifier = Modifier.settingsSearchHighlight("made_by_hari", highlightedKey) { highlightedKey = null },
                            // v14.2.2: static credit row — the Telegram dev link was
                            // removed by the local-only privacy audit, so the row no
                            // longer opens anything.
                            onClick = {}
                        )
                    }

                }
            }

            // ── Apps That Are Being Used As Base ───────────────────────
            RivoAnimatedSection(delayMs = 240L) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RivoSectionHeader(title = "Apps that are being used as base")
                    RivoExpressiveCard {
                        // 1. RivoPhone / Revo Dialer
                        RivoListItem(
                            headline = "RivoPhone (Upstream Base)",
                            supporting = "Based on / Forked from RivoPhoneApp by Grinch_ (https://github.com/user-grinch/RivoPhoneApp)\nCopyright (C) 2025-2026 RivoPhone Project · GNU GPLv3 Section 7",
                            leadingIcon = Icons.Outlined.Code,
                            iconContainerColor = Color(0xFF673AB7),
                            trailingIcon = Icons.AutoMirrored.Filled.ArrowForward,
                            onClick = { openLink(context, "https://github.com/user-grinch/RivoPhoneApp") }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        )
                        // 2. The Dialer
                        RivoListItem(
                            headline = "The Dialer",
                            supporting = "Speed dial & UI enhancements · By modiprincekr-07 (GPL-3.0)",
                            leadingIcon = Icons.Outlined.Code,
                            iconContainerColor = Color(0xFF009688),
                            trailingIcon = Icons.AutoMirrored.Filled.ArrowForward,
                            onClick = { openLink(context, "https://github.com/modiprincekr-07/Ever-Dialer") }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        )
                        // 3. P Dialer
                        RivoListItem(
                            headline = "P Dialer",
                            supporting = "Dialer base fork · By MoHamed-B-M (GPL-3.0)",
                            leadingIcon = Icons.Outlined.Code,
                            iconContainerColor = Color(0xFF2196F3),
                            trailingIcon = Icons.AutoMirrored.Filled.ArrowForward,
                            onClick = { openLink(context, "https://github.com/MoHamed-B-M/Pdialer") }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        )
                        // 4. ShizuCallRecorder
                        RivoListItem(
                            headline = "ShizuCallRecorder",
                            supporting = "Non-root call recording engine · By kitsumed (GPL-3.0 Section 7)",
                            leadingIcon = Icons.Outlined.Code,
                            iconContainerColor = Color(0xFFE91E63),
                            trailingIcon = Icons.AutoMirrored.Filled.ArrowForward,
                            onClick = { openLink(context, "https://github.com/kitsumed/ShizuCallRecorder") }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        )
                        // 5. scrcpy-server
                        RivoListItem(
                            headline = "scrcpy-server",
                            supporting = "Audio & device bridge · By Genymobile & Romain Vimont (Apache-2.0)",
                            leadingIcon = Icons.Outlined.Code,
                            iconContainerColor = Color(0xFF607D8B),
                            trailingIcon = Icons.AutoMirrored.Filled.ArrowForward,
                            onClick = { openLink(context, "https://github.com/Genymobile/scrcpy") }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        )
                        // 6. Liquid Glass
                        RivoListItem(
                            headline = "Liquid Glass",
                            supporting = "Dynamic liquid glass blur effects · By Kyant0 (Apache-2.0)",
                            leadingIcon = Icons.Outlined.Code,
                            iconContainerColor = Color(0xFF00BCD4),
                            trailingIcon = Icons.AutoMirrored.Filled.ArrowForward,
                            onClick = { openLink(context, "https://github.com/Kyant0/AndroidLiquidGlass") }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        )
                        // 7. Quik SMS
                        RivoListItem(
                            headline = "Quik SMS",
                            supporting = "SMS & MMS messaging client · By quik-sms (GPL-3.0)",
                            leadingIcon = Icons.Outlined.Code,
                            iconContainerColor = Color(0xFFFF9800),
                            trailingIcon = Icons.AutoMirrored.Filled.ArrowForward,
                            onClick = { openLink(context, "https://github.com/quik-sms/quik") }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        )
                        // 8. Network Switch
                        RivoListItem(
                            headline = "Network Switch",
                            supporting = "Network mode & SIM switching · By aunchagaonkar (GPL-3.0)",
                            leadingIcon = Icons.Outlined.Code,
                            iconContainerColor = Color(0xFF4CAF50),
                            trailingIcon = Icons.AutoMirrored.Filled.ArrowForward,
                            onClick = { openLink(context, "https://github.com/aunchagaonkar/NetworkSwitch") }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        )
                        // 9. Raise To Answer
                        RivoListItem(
                            headline = "Raise To Answer",
                            supporting = "Sensor-based call gestures · By Sylvia van Os / TheLastProject (MIT)",
                            leadingIcon = Icons.Outlined.Code,
                            iconContainerColor = Color(0xFF009688),
                            trailingIcon = Icons.AutoMirrored.Filled.ArrowForward,
                            onClick = { openLink(context, "https://github.com/TheLastProject/RaiseToAnswer") }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        )
                        // 10. Wallpaper Export
                        RivoListItem(
                            headline = "Wallpaper Export",
                            supporting = "Device wallpaper export helper · By cvzi (GPL-3.0)",
                            leadingIcon = Icons.Outlined.Code,
                            iconContainerColor = Color(0xFF795548),
                            trailingIcon = Icons.AutoMirrored.Filled.ArrowForward,
                            onClick = { openLink(context, "https://github.com/cvzi/WallpaperExport") }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        )
                        // 11. LineageOS Dialer
                        RivoListItem(
                            headline = "LineageOS Dialer",
                            supporting = "Dialer & Telecom utilities · By LineageOS (Apache-2.0)",
                            leadingIcon = Icons.Outlined.Code,
                            iconContainerColor = Color(0xFF3F51B5),
                            trailingIcon = Icons.AutoMirrored.Filled.ArrowForward,
                            onClick = { openLink(context, "https://github.com/Lineageos/android_packages_apps_Dialer") }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        )
                        // 12. LineageOS Messaging
                        RivoListItem(
                            headline = "LineageOS Messaging",
                            supporting = "Messaging utilities · By LineageOS (Apache-2.0)",
                            leadingIcon = Icons.Outlined.Code,
                            iconContainerColor = Color(0xFF795548),
                            trailingIcon = Icons.AutoMirrored.Filled.ArrowForward,
                            onClick = { openLink(context, "https://github.com/LineageOS/android_packages_apps_Messaging") }
                        )
                    }
                }
            }

            // ── Subtle Footer ─────────────────────────────────────────
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "SmartDialer Pro • Material You • Built with ♥",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
        }

    }
}

@Composable
private fun AboutStatCard(
    label: String,
    value: String,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 0.dp,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}
