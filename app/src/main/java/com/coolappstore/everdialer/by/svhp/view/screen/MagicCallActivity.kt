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
 * The fake outgoing-call screen. This is NOT the real InCallActivity and
 * touches no Telecom state: it only looks like a call. Phases:
 * Calling (1-2s) -> Ringing (2-3 rings, ringtone on the speaker) ->
 * Ongoing (timer, auto-cut at the chosen duration). Ending early counts
 * as missed. Back / Home never ends the call — the Return-to-call banner
 * in MainActivity and the ongoing notification bring the user back.
 */

package com.coolappstore.everdialer.by.svhp.view.screen

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.addCallback
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.draw.scale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.coolappstore.everdialer.by.svhp.controller.util.DialpadTonePlayer
import com.coolappstore.everdialer.by.svhp.controller.util.DialpadToneStyle
import com.coolappstore.everdialer.by.svhp.controller.util.LiquidGlassElementConfig
import com.coolappstore.everdialer.by.svhp.controller.util.MagicCallAmbient
import com.coolappstore.everdialer.by.svhp.controller.util.MagicCallAmbientPreset
import com.coolappstore.everdialer.by.svhp.controller.util.MagicCallLogWriter
import com.coolappstore.everdialer.by.svhp.controller.util.MagicCallNotifications
import com.coolappstore.everdialer.by.svhp.controller.util.MagicCallPhase
import com.coolappstore.everdialer.by.svhp.controller.util.MagicCallService
import com.coolappstore.everdialer.by.svhp.controller.util.MagicCallSession
import com.coolappstore.everdialer.by.svhp.controller.util.PreferenceManager
import com.coolappstore.everdialer.by.svhp.liquidglass.Backdrop
import com.coolappstore.everdialer.by.svhp.liquidglass.backdrops.layerBackdrop
import com.coolappstore.everdialer.by.svhp.liquidglass.backdrops.rememberLayerBackdrop
import com.coolappstore.everdialer.by.svhp.view.components.RivoAvatar
import com.coolappstore.everdialer.by.svhp.view.components.liquidGlassSurface
import com.coolappstore.everdialer.by.svhp.view.components.rememberLiquidGlassTestEffects
import com.coolappstore.everdialer.by.svhp.view.theme.Rivo4Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

class MagicCallActivity : ComponentActivity() {

    companion object {
        const val EXTRA_NUMBER = "magic_call_number"
        const val EXTRA_DISPLAY_NAME = "magic_call_display_name"
        const val EXTRA_PHOTO_URI = "magic_call_photo_uri"
        const val EXTRA_DURATION_SEC = "magic_call_duration_sec"
        const val EXTRA_SIM_SLOT = "magic_call_sim_slot"
        const val EXTRA_SIM_LABEL = "magic_call_sim_label"
        const val EXTRA_SIM_COLOR = "magic_call_sim_color"
        const val EXTRA_SIM_HANDLE_ID = "magic_call_sim_handle_id"
        const val EXTRA_SIM_COMPONENT = "magic_call_sim_component"
    }

    private var ringtonePlayer: MediaPlayer? = null
    private var toneGenerator: ToneGenerator? = null
    @Volatile
    private var finishing = false
    @Volatile
    private var phaseMachineRunning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // v14.2.2: edge-to-edge like the real CallActivity — the theme draws
        // transparent system bars with shortEdges cutout mode, so without this
        // the content sits against/under the notch. Insets are then applied
        // manually (frozen) to the content Column below.
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // Back / Home never ends a Magic Call — it only leaves the screen.
        onBackPressedDispatcher.addCallback(this) { moveTaskToBack(true) }

        // v14.2.10 re-entry guard (Sam: ended call stays in Recents, and
        // tapping it starts a FRESH call): the engine is the ONLY session
        // starter — MagicCallEngine.startMagicCall starts the session
        // BEFORE launching this Activity — so a legit launch always
        // arrives with an active session. No active session here means a
        // stale Recents entry (or a process-death recreation, where the
        // in-memory session is gone): NEVER start a fresh call from the
        // stored intent — remove the task without showing anything.
        // ENDED counts as not-active: the call is over, resuming its
        // screen would only re-show a dead call.
        val activeState = MagicCallSession.state.value
        if (activeState == null || activeState.phase == MagicCallPhase.ENDED) {
            finishAndRemoveTask()
            return
        }
        // v14.2.10 — re-arm the crash guard: this screen draws glass
        // (buttons/keypad) and MainActivity's onStop cleared the marker
        // when this Activity came up, so a native crash here would
        // otherwise leave no trace for the next launch.
        try {
            com.coolappstore.everdialer.by.svhp.crash.StartupGuard.rearmMarkerIfGlassOn(this)
        } catch (_: Throwable) {
        }
        // v14.2.3: the foreground service owns the session + notification —
        // make sure it is running (e.g. when returning via the banner or
        // the notification tap, or after the system killed it).
        MagicCallService.start(this)

        setContent {
            Rivo4Theme {
                MagicCallScreenContent(
                    onEnd = { finishCall(completed = false) },
                    onUnavailable = { label ->
                        Toast.makeText(this, "$label is not available in a Magic Call", Toast.LENGTH_SHORT).show()
                    }
                )
            }
        }

        lifecycleScope.launch { runPhaseMachine() }
        lifecycleScope.launch {
            // React to notification actions (End / Mute / Speaker) and refresh
            // the notification when mute/speaker state changes.
            var lastNotified = ""
            MagicCallSession.state.collect { state ->
                if (state == null) return@collect
                val key = "${state.phase}|${state.muted}|${state.speaker}"
                if (key != lastNotified) {
                    lastNotified = key
                    if (state.phase != MagicCallPhase.ENDED) {
                        MagicCallNotifications.show(this@MagicCallActivity, state)
                    }
                }
                if (state.phase == MagicCallPhase.ENDED) {
                    finishCall(completed = state.completed)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // v14.2.10 re-entry guard: same rule as onCreate — no active
        // session means this is a stale Recents tap (the task's stored
        // intent still carries the old number + duration); never re-init
        // a call from it. The engine already started the session for any
        // legit new call before launching us, so nothing is lost here.
        val activeState = MagicCallSession.state.value
        if (activeState == null || activeState.phase == MagicCallPhase.ENDED) {
            finishAndRemoveTask()
            return
        }
        MagicCallService.start(this)
        if (!phaseMachineRunning) lifecycleScope.launch { runPhaseMachine() }
    }

    override fun onDestroy() {
        stopRingtone()
        MagicCallAmbient.stop()
        // v14.2.10 — clean end of the call screen: clear the crash
        // guard marker (re-armed in onCreate); a native crash would
        // have killed the process before this runs, so the marker
        // staying means the next launch forces glass OFF.
        try {
            com.coolappstore.everdialer.by.svhp.crash.StartupGuard.markCleanExit(this)
        } catch (_: Throwable) {
        }
        // v14.2.3: do NOT cancel the notification and do NOT clear the
        // session here. The old code did both whenever the Activity died
        // without a clean end — which is exactly what the system does when
        // it kills a backgrounded Activity — so Back + system kill made
        // the banner and the notification vanish and the call silently
        // die (Sam: "Back kar du to call screen gayab ho jata hai"). The
        // foreground service now owns the session + notification and the
        // end-of-call cleanup; this Activity only owns its sounds.
        super.onDestroy()
    }

    /**
     * Calling (1-2s) -> Ringing (2-3 rings, 6-9s) -> Ongoing (timer, auto-cut).
     *
     * v14.2.3: resume-aware. The machine used to always restart from CALLING,
     * which was fine while the Activity could never die mid-call — but now
     * that Back / system kill can leave the Activity dead and the user can
     * come back via the banner/notification, re-entering must continue
     * from the CURRENT phase (a resumed ONGOING call must not re-ring or
     * reset its timer). Guarded by [phaseMachineRunning] so onNewIntent
     * can never start a second machine next to the first.
     */
    private suspend fun runPhaseMachine() {
        if (phaseMachineRunning) return
        phaseMachineRunning = true
        try {
            var state = MagicCallSession.state.value ?: return
            if (state.phase == MagicCallPhase.CALLING) {
                delay(Random.nextLong(1000, 2001))
                if (finishing) return
                MagicCallSession.setPhase(MagicCallPhase.RINGING)
                MagicCallNotifications.show(this, MagicCallSession.state.value ?: return)
                state = MagicCallSession.state.value ?: return
            }
            if (state.phase == MagicCallPhase.RINGING) {
                startRingtone()
                val rings = Random.nextInt(2, 4) // 2-3 rings
                repeat(rings) {
                    delay(3000)
                    if (finishing) return
                }
                stopRingtone()
                if (finishing) return
                val connectedAt = System.currentTimeMillis()
                MagicCallSession.setConnected(connectedAt)
                val prefs = PreferenceManager(this)
                val ambient = prefs.getString(PreferenceManager.KEY_MAGIC_CALL_AMBIENT, MagicCallAmbientPreset.TRAFFIC)
                    ?: MagicCallAmbientPreset.TRAFFIC
                MagicCallAmbient.start(ambient)
                MagicCallNotifications.show(this, MagicCallSession.state.value ?: return)
                state = MagicCallSession.state.value ?: return
            }
            if (state.phase == MagicCallPhase.ONGOING) {
                // Timer: connected time counts toward the chosen duration.
                // connectedAtMs survives the Activity dying (it lives in the
                // session), so a resumed call continues its real timer.
                while (true) {
                    delay(1000)
                    if (finishing) return
                    val current = MagicCallSession.state.value ?: return
                    if (current.phase != MagicCallPhase.ONGOING) return
                    val elapsed = ((System.currentTimeMillis() - current.connectedAtMs) / 1000).toInt()
                    MagicCallSession.setElapsed(elapsed)
                    if (elapsed >= current.targetDurationSec) {
                        finishCall(completed = true)
                        return
                    }
                }
            }
        } finally {
            phaseMachineRunning = false
        }
    }

    private fun startRingtone() {
        stopRingtone()
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            if (uri != null) {
                val player = MediaPlayer().apply {
                    setDataSource(this@MagicCallActivity, uri)
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    isLooping = true
                    prepare()
                }
                // Full volume on the media/speaker path (same choice as SmartDialer2 v2).
                val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                try {
                    am?.setStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        am.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
                        0
                    )
                } catch (_: Exception) {
                }
                player.start()
                ringtonePlayer = player
                return
            }
        } catch (_: Exception) {
            stopRingtone()
        }
        // Fallback when the device has no ringtone set: a repeating ring tone.
        try {
            val gen = ToneGenerator(AudioManager.STREAM_MUSIC, 100)
            toneGenerator = gen
            lifecycleScope.launch {
                while (toneGenerator != null && !finishing) {
                    try {
                        gen.startTone(ToneGenerator.TONE_SUP_RINGTONE, 2500)
                    } catch (_: Exception) {
                    }
                    delay(3000)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun stopRingtone() {
        try {
            ringtonePlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            ringtonePlayer?.release()
        } catch (_: Exception) {
        }
        ringtonePlayer = null
        try {
            toneGenerator?.release()
        } catch (_: Exception) {
        }
        toneGenerator = null
    }

    /**
     * Ends the call once: stops sound, writes the real call-log entry,
     * shows the missed notification when ended early, then closes.
     * Manual end before the full duration counts as missed.
     *
     * v14.2.3: the log write is claimed through
     * MagicCallSession.tryClaimEndCleanup() — the foreground service
     * observes the same ENDED state and would write the same entry, so
     * exactly one of the two does it. If the service already claimed it
     * (Activity was dead when the call ended), just close. The ongoing
     * notification is NOT cancelled here — the service owns it and
     * removes it when it stops.
     */
    private fun finishCall(completed: Boolean) {
        if (finishing) return
        finishing = true
        val state = MagicCallSession.state.value
        if (state == null) {
            // v14.2.10: remove the task from Recents too (see below).
            finishAndRemoveTask()
            return
        }
        // Mark ended first so the state collector does not re-enter here.
        MagicCallSession.end(completed)
        stopRingtone()
        MagicCallAmbient.stop()
        if (!MagicCallSession.tryClaimEndCleanup()) {
            // v14.2.10: the service already did the cleanup — just close
            // AND remove the task (finish() alone leaves the dead call
            // screen in Recents, and tapping it used to start a fresh
            // call — Sam 2026-11-30).
            finishAndRemoveTask()
            return
        }
        val finalState = MagicCallSession.state.value ?: state
        lifecycleScope.launch(Dispatchers.IO) {
            val prefs = PreferenceManager(this@MagicCallActivity)
            val result = try {
                MagicCallLogWriter.write(this@MagicCallActivity, prefs, finalState)
            } catch (_: Exception) {
                MagicCallLogWriter.Result(written = false, wasMissed = !completed)
            }
            withContext(Dispatchers.Main) {
                if (!result.written) {
                    Toast.makeText(
                        this@MagicCallActivity,
                        "Call log not saved — set SmartDialer Pro as default dialer or grant call log permission",
                        Toast.LENGTH_LONG
                    ).show()
                } else if (result.wasMissed) {
                    MagicCallNotifications.showMissed(this@MagicCallActivity, finalState)
                }
                MagicCallSession.clear()
                // v14.2.10: finishAndRemoveTask() — a plain finish() leaves
                // this singleInstance task in Recents after the call ends,
                // and tapping it re-opened the call screen (Sam 2026-11-30).
                // Ongoing-call Back = minimise is untouched: that path
                // never reaches here (it only calls moveTaskToBack).
                finishAndRemoveTask()
            }
        }
    }
}

private fun formatMagicTimer(seconds: Int): String {
    val m = seconds / 60
    val s = seconds % 60
    return "%02d:%02d".format(m, s)
}

@Composable
private fun MagicCallControlButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    // v14.2.5 Liquid Glass TEST: inactive circles refract the screen
    // behind them; the active (on) state keeps its solid primary
    // highlight so it still reads clearly, and the red End button
    // (not this composable) stays solid red with no glass at all.
    backdrop: Backdrop? = null,
    glassEnabled: Boolean = false,
    glassConfig: LiquidGlassElementConfig? = null
) {
    val useGlass = glassEnabled && !active && backdrop != null && glassConfig != null
    // v14.2.11: isolation test flags (Blur / Highlight / Lens).
    val lgTest = rememberLiquidGlassTestEffects()
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(60.dp)
                .clip(CircleShape)
                .then(
                    if (useGlass) {
                        Modifier.liquidGlassSurface(
                            backdrop = backdrop,
                            shape = { CircleShape },
                            config = glassConfig!!,
                            enabled = true,
                            surfaceColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.35f),
                            test = lgTest
                        )
                    } else {
                        Modifier.background(
                            if (active) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(26.dp)
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun MagicCallScreenContent(
    onEnd: () -> Unit,
    onUnavailable: (String) -> Unit
) {
    val context = LocalContext.current
    val state by MagicCallSession.state.collectAsState()
    val current = state
    if (current == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(text = "No active Magic Call", style = MaterialTheme.typography.bodyLarge)
        }
        return
    }
    var keypadVisible by remember { mutableStateOf(false) }
    val prefs = remember { PreferenceManager(context) }
    // v14.2.5 Liquid Glass TEST: this Activity has its own composition
    // (MainActivity's global backdrop is NOT available here), so it owns
    // a local layer backdrop over the whole screen. The six control
    // circles refract it; the red End button stays solid red.
    val settingsVer by prefs.settingsChanged.collectAsState()
    val callBackdrop = rememberLayerBackdrop()
    val buttonsGlassOn = remember(settingsVer) {
        prefs.getBoolean(PreferenceManager.KEY_LIQUID_GLASS, false)
    } && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val buttonsGlassConfig = remember(settingsVer) {
        prefs.getLiquidGlassConfig(PreferenceManager.KEY_LG_MAGIC_BUTTONS)
    }
    // v14.2.11: isolation test flags (Blur / Highlight / Lens).
    val lgTest = rememberLiquidGlassTestEffects()
    // v14.2.13 — Marker #8: master ON + all three test effects OFF
    // still crashed natively. This screen's layer was attached
    // UNCONDITIONALLY; now it attaches only when at least one effect
    // will actually run. The control circles keep their own gating
    // (buttonsGlassOn) — with the layer detached they sample an
    // unattached backdrop, which LayerBackdrop.drawBackdrop safely
    // no-ops on (layerCoordinates == null → return).
    val needCallBackdropLayer = remember(settingsVer, lgTest) {
        buttonsGlassOn && (lgTest.blur || lgTest.highlight || lgTest.lens)
    }
    val ambientLabel = remember {
        MagicCallAmbientPreset.label(
            prefs.getString(PreferenceManager.KEY_MAGIC_CALL_AMBIENT, MagicCallAmbientPreset.TRAFFIC)
                ?: MagicCallAmbientPreset.TRAFFIC
        )
    }
    val statusText = when (current.phase) {
        MagicCallPhase.CALLING -> "Calling…"
        MagicCallPhase.RINGING -> "Ringing…"
        MagicCallPhase.ONGOING -> formatMagicTimer(current.elapsedSec)
        MagicCallPhase.ENDED -> "Call ended"
    }
    val statusCaption = when (current.phase) {
        MagicCallPhase.ONGOING -> "Ongoing Call  •  Magic Call"
        else -> "Magic Call (Outgoing)"
    }

    // v14.2.1: the screen is a Box so the DTMF keypad can be a bottom
    // OVERLAY (same as the real CallActivity) instead of an inline grid
    // that pushed the controls off-screen and clipped the * 0 # row.
    // v14.2.2: notch / safe-area insets — max(status bar, display cutout)
    // + 32dp, frozen once with remember.
    // v14.2.4 — WHY v14.2.2 DID NOT WORK (root cause, measured from Sam's
    // 20:32 IST screenshot, not guessed): the "frozen" value was frozen at
    // ZERO. `remember { topInset }` snapshots WindowInsets at the FIRST
    // composition, and at first composition the AndroidComposeView has
    // usually NOT yet received the WindowInsets dispatch, so
    // statusBars.getTop() / displayCutout.getTop() both return 0 — and
    // remember (no keys) never re-reads, so the zero stuck for the whole
    // call. Proof from the screenshot (924x2048 file, iQOO Z10 5G):
    // status-bar icons end ~y=65px, the "Magic Call (Outgoing)" title
    // starts at y=81px = ~95 physical px = ~35dp — exactly the static
    // 32dp padding + ~0 inset, NOT 32dp + ~28dp inset (~60dp) as the
    // v14.2.2 comment claimed. The real CallActivity has the SAME frozen
    // pattern (lines 2744-2745) but is masked by the 100-180dp FIXED top
    // padding on its caller-info Column — the Magic Call screen copied
    // the freeze but not the big fixed offset, so it alone showed the bug.
    // FIX: read the insets LIVE (no remember). Compose WindowInsets are
    // observable state — reading them in composition subscribes the
    // composable, so when the real insets arrive a frame later the
    // padding recomposes to the correct value. Plus a 20dp extra gap
    // below the inset, and a 28dp floor on the inset itself so even a
    // device/OEM that reports a 0 cutout still clears the status bar.
    // Title top ends up at ~48dp (28 inset + 20 gap) — clear of the
    // centred punch-hole with a visible gap. Same live-read fix for the
    // bottom inset (it had the identical freeze bug — the End button was
    // sitting on the gesture bar). The keypad overlay already used the
    // live navigationBarsPadding() modifier and is untouched.
    val liveTopInset = with(LocalDensity.current) {
        maxOf(
            WindowInsets.statusBars.getTop(this),
            WindowInsets.displayCutout.getTop(this)
        ).toDp()
    }
    val liveBottomInset = with(LocalDensity.current) {
        WindowInsets.navigationBars.getBottom(this).toDp()
    }
    // Floor: never trust a 0 inset — 28dp is a normal status-bar height.
    val safeTopInset = maxOf(liveTopInset, 28.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            // v14.2.5: record the screen into the local backdrop so the
            // control circles (and the keypad overlay) can refract it.
            // v14.2.13: gated — only when at least one effect is
            // actually enabled (Marker #8). Notch/insets code above
            // is untouched.
            .then(if (needCallBackdropLayer) Modifier.layerBackdrop(callBackdrop) else Modifier)
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp).padding(top = 20.dp + safeTopInset, bottom = 32.dp + liveBottomInset),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = statusCaption,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = statusText,
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(28.dp))
        RivoAvatar(
            name = current.displayName?.takeIf { it.isNotBlank() } ?: current.number,
            photoUri = current.photoUri,
            modifier = Modifier.size(120.dp),
            size = 120.dp
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = current.displayName?.takeIf { it.isNotBlank() } ?: current.number,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        if (!current.displayName.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = current.number,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SimCardIconWithNumber(
                simSlotNumber = "${current.simSlot + 1}",
                tint = Color(current.simColorInt),
                isLarge = false
            )
            Text(
                text = current.simLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Ambient: $ambientLabel",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.weight(1f))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            MagicCallControlButton(
                icon = if (current.muted) Icons.Default.MicOff else Icons.Default.Mic,
                label = "Mute",
                active = current.muted,
                onClick = { MagicCallSession.toggleMute() },
                backdrop = callBackdrop,
                glassEnabled = buttonsGlassOn,
                glassConfig = buttonsGlassConfig
            )
            MagicCallControlButton(
                icon = Icons.Default.VolumeUp,
                label = "Speaker",
                active = current.speaker,
                onClick = { MagicCallSession.toggleSpeaker() },
                backdrop = callBackdrop,
                glassEnabled = buttonsGlassOn,
                glassConfig = buttonsGlassConfig
            )
            MagicCallControlButton(
                icon = Icons.Default.Dialpad,
                label = "Keypad",
                active = keypadVisible,
                onClick = { keypadVisible = !keypadVisible },
                backdrop = callBackdrop,
                glassEnabled = buttonsGlassOn,
                glassConfig = buttonsGlassConfig
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            MagicCallControlButton(
                icon = Icons.Default.PersonAdd,
                label = "Add call",
                active = false,
                onClick = { onUnavailable("Add call") },
                backdrop = callBackdrop,
                glassEnabled = buttonsGlassOn,
                glassConfig = buttonsGlassConfig
            )
            MagicCallControlButton(
                icon = Icons.Default.Pause,
                label = "Hold",
                active = false,
                onClick = { onUnavailable("Hold") },
                backdrop = callBackdrop,
                glassEnabled = buttonsGlassOn,
                glassConfig = buttonsGlassConfig
            )
            MagicCallControlButton(
                icon = Icons.Default.FiberManualRecord,
                label = "Record",
                active = false,
                onClick = { onUnavailable("Record") },
                backdrop = callBackdrop,
                glassEnabled = buttonsGlassOn,
                glassConfig = buttonsGlassConfig
            )
        }
        Spacer(modifier = Modifier.height(28.dp))
        Button(
            onClick = onEnd,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = Color.White
            ),
            modifier = Modifier.size(76.dp),
            shape = CircleShape,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
        ) {
            Icon(
                Icons.Default.CallEnd,
                contentDescription = "End call",
                modifier = Modifier.size(36.dp)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "End",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

        // ── Dialpad overlay — last child of the Box, never shifts the
        // main layout, exactly like the real CallActivity: dimmed scrim,
        // bottom sheet with drag handle, "Dialpad" title + Close, DTMF
        // digits above the grid, 4 full rows + a backspace row. The old
        // inline grid was 240dp tall for 292dp of keys, so the * 0 # row
        // was clipped — the overlay grid sizes itself, so it cannot clip.
        // Keypad starts CLOSED (keypadVisible = false), same as the real
        // screen's showDialpad = false; the Keypad button toggles it.
        if (keypadVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    // v14.2.5: glass keypad sheet over the same local
                    // backdrop; transparent container so the refraction
                    // shows, frost painted by liquidGlassSurface.
                    color = if (buttonsGlassOn) Color.Transparent else MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .liquidGlassSurface(
                            backdrop = callBackdrop,
                            shape = { RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp) },
                            config = buttonsGlassConfig,
                            enabled = buttonsGlassOn,
                            surfaceColor = if (buttonsGlassOn) MaterialTheme.colorScheme.surface.copy(alpha = 0.5f) else null,
                            test = lgTest
                        )
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = RoundedCornerShape(3.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                                modifier = Modifier.size(width = 36.dp, height = 4.dp)
                            ) {}
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Dialpad", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            IconButton(onClick = { keypadVisible = false }) {
                                Icon(Icons.Default.Close, contentDescription = "Close keypad")
                            }
                        }
                        if (current.dtmfDigits.isNotEmpty()) {
                            Text(
                                text = current.dtmfDigits,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Light,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                                textAlign = TextAlign.Center
                            )
                        }
                        MagicCallDialPad(
                            onDigit = { digit ->
                                MagicCallSession.appendDtmf(digit)
                                try {
                                    DialpadTonePlayer.play(context, digit, DialpadToneStyle.STANDARD)
                                } catch (_: Exception) {
                                }
                            },
                            onBackspace = { MagicCallSession.dropLastDtmf() },
                            onLongBackspace = { MagicCallSession.clearDtmf() }
                        )
                    }
                }
            }
        }
    }
}

/**
 * DTMF keypad for a Magic Call — mirrors the real CallActivity's
 * InCallDialPad (private there, so replicated here with the same
 * sizing): 4 rows of 58dp keys with letter sub-labels, plus a
 * centred backspace row (tap = delete one, long-press = clear all).
 */
@Composable
private fun MagicCallDialPad(
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onLongBackspace: () -> Unit
) {
    val keys = listOf(
        listOf("1" to "", "2" to "ABC", "3" to "DEF"),
        listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
        listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
        listOf("*" to "", "0" to "+", "#" to "")
    )

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        keys.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                row.forEach { (digit, letters) ->
                    val interaction = remember { MutableInteractionSource() }
                    val isPressed by interaction.collectIsPressedAsState()
                    val keyRadius by animateDpAsState(
                        if (isPressed) 14.dp else 22.dp,
                        spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMedium),
                        label = "magicKeyR"
                    )
                    Surface(
                        onClick = { onDigit(digit) },
                        shape = RoundedCornerShape(keyRadius),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.weight(1f).height(58.dp).scale(if (isPressed) 0.92f else 1f),
                        interactionSource = interaction
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(digit, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
                            if (letters.isNotEmpty()) {
                                Text(
                                    letters,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 9.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // Backspace row (tap = delete one digit, long-press = clear all).
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.5f)
                    .height(56.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .combinedClickable(
                        onClick = onBackspace,
                        onLongClick = onLongBackspace
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Backspace, contentDescription = "Backspace", modifier = Modifier.size(22.dp))
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}
