package com.coolappstore.evercallrecorder.by.svhp

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.coolappstore.evercallrecorder.by.svhp.data.AppPreferences
import com.coolappstore.evercallrecorder.by.svhp.onboarding.OnboardingStatus
import com.coolappstore.evercallrecorder.by.svhp.ui.screens.DisclaimerScreen
import com.coolappstore.evercallrecorder.by.svhp.ui.screens.HomeScreen
import com.coolappstore.evercallrecorder.by.svhp.ui.screens.AppLockScreen
import com.coolappstore.evercallrecorder.by.svhp.ui.screens.InAppWebViewScreen
import com.coolappstore.evercallrecorder.by.svhp.ui.screens.PermissionsScreen
import com.coolappstore.evercallrecorder.by.svhp.ui.screens.PlaybackScreen
import com.coolappstore.evercallrecorder.by.svhp.ui.screens.SettingsScreen
import com.coolappstore.evercallrecorder.by.svhp.ui.screens.WelcomeDialog
import com.coolappstore.evercallrecorder.by.svhp.ui.theme.ShizucallrecorderTheme
import com.coolappstore.evercallrecorder.by.svhp.ui.viewmodels.AppLockViewModel
import com.coolappstore.evercallrecorder.by.svhp.ui.viewmodels.AppNavigationViewModel
import com.coolappstore.evercallrecorder.by.svhp.ui.viewmodels.RecordingItem
import com.coolappstore.evercallrecorder.by.svhp.ui.viewmodels.SettingsViewModel
import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsControllerCompat

private enum class AppScreen { Disclaimer, Permissions, Home }
private enum class SubScreen(val depth: Int) { None(0), Settings(1), Playback(1), WebView(2) }

private val NavEasing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
private const val DURATION_IN  = 460
private const val DURATION_OUT = 340

private fun enterTransition() =
    slideInHorizontally(tween(DURATION_IN, easing = NavEasing)) { (it * 0.20f).toInt() } +
    fadeIn(tween(DURATION_IN, easing = NavEasing))

private fun exitTransition() =
    slideOutHorizontally(tween(DURATION_OUT, easing = NavEasing)) { -(it * 0.08f).toInt() } +
    fadeOut(tween(DURATION_OUT - 40, easing = NavEasing))

private fun popEnterTransition() =
    slideInHorizontally(tween(DURATION_IN, easing = NavEasing)) { -(it * 0.20f).toInt() } +
    fadeIn(tween(DURATION_IN, easing = NavEasing))

private fun popExitTransition() =
    slideOutHorizontally(tween(DURATION_OUT, easing = NavEasing)) { (it * 0.08f).toInt() } +
    fadeOut(tween(DURATION_OUT - 40, easing = NavEasing))

@Composable
fun AppNavigationScreen(openSettingsDirectly: Boolean = false) {
    val activityContext = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val appNavViewModel: AppNavigationViewModel = viewModel()
    val settingsViewModel: SettingsViewModel = viewModel()
    val appLockViewModel: AppLockViewModel = viewModel()
    val onboardingStatus by appNavViewModel.onboardingStatus.collectAsState()
    val settingsUpdateTrigger by settingsViewModel.updateTrigger.collectAsState()
    val isAppLockUnlocked by appLockViewModel.isUnlocked.collectAsState()
    val preferences = settingsViewModel.preferences

    var subScreen by rememberSaveable { mutableStateOf(if (openSettingsDirectly) SubScreen.Settings else SubScreen.None) }
    var selectedRecording by remember { mutableStateOf<RecordingItem?>(null) }
    var highlightQuery by remember { mutableStateOf("") }
    var webViewUrl by remember { mutableStateOf("") }
    var webViewEnableDownloads by remember { mutableStateOf(false) }
    var webViewBottomPadding by remember { mutableStateOf(24) } // dp value

    // ── First-launch welcome dialog (local only; restored — it was removed
    // together with the auto-update block in v14.2.2, leaving its use below
    // unresolved) ──────────────────────────────────────────────────────────
    var showWelcomeDialog by remember { mutableStateOf(!preferences.isWelcomeShown()) }

    val goBack: () -> Unit = {
        // When this Activity was launched to jump straight to Settings (Ever Dialer's
        // Recordings tab → gear icon), there is no "Home" screen of this module to fall back
        // to — this whole Activity only exists for that Settings shortcut. Pressing back from
        // Settings in that case should finish the Activity and return to Ever Dialer's own
        // Recordings tab, not reveal this module's own (separate/duplicate) recordings list.
        if (subScreen == SubScreen.Settings && openSettingsDirectly) {
            (activityContext as? Activity)?.finish()
        } else {
            subScreen = SubScreen.None
        }
    }

    LaunchedEffect(settingsUpdateTrigger) {
        val newStatus = OnboardingStatus.getStatus(activityContext, preferences)
        if (newStatus != onboardingStatus) appNavViewModel.refresh()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    appNavViewModel.refresh()
                    settingsViewModel.refresh()
                }
                Lifecycle.Event.ON_STOP -> {
                    // isChangingConfigurations is true during rotation / other config changes —
                    // don't re-lock in that case, only when the app genuinely goes to background.
                    val isConfigChange = (activityContext as? Activity)?.isChangingConfigurations == true
                    if (!isConfigChange) appLockViewModel.lock()
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var rivoPrefsTrigger by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val rivoPrefs = activityContext.getSharedPreferences("rivo_prefs", Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            rivoPrefsTrigger++
        }
        rivoPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            rivoPrefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    val systemIsDark = isSystemInDarkTheme()

    val darkTheme = remember(settingsUpdateTrigger, rivoPrefsTrigger, systemIsDark) {
        when (preferences.getThemeMode()) {
            AppPreferences.ThemeMode.LIGHT, AppPreferences.ThemeMode.WHITE -> false
            AppPreferences.ThemeMode.DARK,  AppPreferences.ThemeMode.BLACK -> true
            AppPreferences.ThemeMode.SYSTEM -> systemIsDark
            AppPreferences.ThemeMode.AUTO_WB -> systemIsDark
        }
    }

    // Respect the user's dynamic color preference; fall back to accent color when off
    val isDynamicColor = remember(settingsUpdateTrigger, rivoPrefsTrigger) { preferences.isDynamicColorEnabled() }
    val accentArgb     = remember(settingsUpdateTrigger, rivoPrefsTrigger) { preferences.getAccentColor() }

    // Pure white/black override: background is pure white/black, but accent/dynamic still applies
    val isPureWhite = remember(settingsUpdateTrigger, rivoPrefsTrigger, systemIsDark) {
        preferences.getThemeMode() == AppPreferences.ThemeMode.WHITE ||
            (preferences.getThemeMode() == AppPreferences.ThemeMode.AUTO_WB && !systemIsDark)
    }
    val isPureBlack = remember(settingsUpdateTrigger, rivoPrefsTrigger, systemIsDark) {
        preferences.getThemeMode() == AppPreferences.ThemeMode.BLACK ||
            (preferences.getThemeMode() == AppPreferences.ThemeMode.AUTO_WB && systemIsDark)
    }
    val resolvedAccentArgb: Int? = if (!isDynamicColor) accentArgb else null
    val resolvedDynamicColor = isDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val fontFamily = remember(settingsUpdateTrigger, rivoPrefsTrigger) { preferences.getCustomFontFamily() }

    key(rivoPrefsTrigger) {
        ShizucallrecorderTheme(
            darkTheme    = darkTheme,
            dynamicColor = resolvedDynamicColor,
            accentArgb   = resolvedAccentArgb,
            isPureWhite  = isPureWhite,
            isPureBlack  = isPureBlack,
            fontFamily   = fontFamily
        ) {
        // ── Fix status bar icon colours to match in-app theme ─────────────
        val view = LocalView.current
        if (!view.isInEditMode) {
            SideEffect {
                val window = (view.context as Activity).window
                WindowInsetsControllerCompat(window, view).apply {
                    isAppearanceLightStatusBars     = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }

        // ── First-launch welcome dialog ───────────────────────────────────────

        Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            val screen = resolveScreen(onboardingStatus)
            val isAppLocked = screen == AppScreen.Home && preferences.isAppLockEnabled() && !isAppLockUnlocked
            BackHandler(enabled = subScreen != SubScreen.None && !isAppLocked) { goBack() }

            when (screen) {
                AppScreen.Disclaimer -> DisclaimerScreen(
                    onContinue = {
                        preferences.setDisclaimerAccepted(true)
                        appNavViewModel.refresh()
                    }
                )
                AppScreen.Permissions -> PermissionsScreen(
                    status = onboardingStatus,
                    onPermissionGranted = { appNavViewModel.refresh() },
                    onSkip = { appNavViewModel.skipOnboarding() }
                )
                AppScreen.Home -> {
                    if (isAppLocked) {
                        AppLockScreen(
                            method = preferences.getAppLockMethod(),
                            onVerifySecret = { secret -> preferences.verifyAppLockSecret(secret) },
                            onUnlocked = { appLockViewModel.unlock() }
                        )
                    } else {
                    AnimatedContent(
                        targetState = subScreen,
                        transitionSpec = {
                            val pushing = targetState.depth >= initialState.depth
                            if (pushing) enterTransition() togetherWith exitTransition()
                            else popEnterTransition() togetherWith popExitTransition()
                        },
                        label = "SubScreen"
                    ) { target ->
                        Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            when (target) {
                                SubScreen.Settings -> SettingsScreen(
                            viewModel = settingsViewModel,
                            onBack = goBack,
                            onOpenWebView = { url, enableDownloads, extraBottomDp ->
                                webViewUrl = url
                                webViewEnableDownloads = enableDownloads
                                webViewBottomPadding = extraBottomDp
                                subScreen = SubScreen.WebView
                            }
                        )
                                SubScreen.WebView -> InAppWebViewScreen(
                                    url = webViewUrl,
                                    onBack = goBack,
                                    enableDownloads = webViewEnableDownloads,
                                    backButtonBottomPadding = webViewBottomPadding.dp
                                )
                                SubScreen.Playback -> {
                                    val rec = selectedRecording
                                    if (rec != null) PlaybackScreen(recording = rec, onBack = goBack, highlightQuery = highlightQuery)
                                }
                                SubScreen.None -> HomeScreen(
                                    appVersion = settingsViewModel.getAppVersion(),
                                    onSettingsClick = { subScreen = SubScreen.Settings },
                                    onRecordingClick = { recording, query ->
                                        selectedRecording = recording
                                        highlightQuery = query
                                        subScreen = SubScreen.Playback
                                    }
                                )
                            }
                        }
                    }

                    if (showWelcomeDialog) {
                        WelcomeDialog(
                            onDismiss = {
                                preferences.setWelcomeShown(true)
                                showWelcomeDialog = false
                            }
                        )
                    }
                    }
                }
            }
        }
    }
    }
}

private fun resolveScreen(status: OnboardingStatus.Status): AppScreen = when {
    !status.disclaimerAccepted -> AppScreen.Disclaimer
    !status.isComplete()       -> AppScreen.Permissions
    else                       -> AppScreen.Home
}
