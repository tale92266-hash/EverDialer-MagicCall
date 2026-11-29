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
 * Foreground service that owns a running Magic Call (v14.2.3, Sam's
 * order — Back must not kill the call, and the notification must show).
 *
 * Why this exists: until v14.2.2 the ongoing notification was posted
 * only by MagicCallActivity, and onDestroy() cancelled it and cleared
 * the session whenever the Activity died without a clean end. The
 * Activity is singleInstance + excludeFromRecents, so once the system
 * killed the backgrounded Activity the banner and the notification
 * both vanished and the call was silently dead — Sam's "Back kar du to
 * call screen gayab ho jata hai". The service fixes both halves:
 *  - it posts the ongoing notification from the foreground (a foreground
 *    service notification is shown even when POST_NOTIFICATIONS was
 *    denied, and it survives the Activity dying), and
 *  - it owns the end-of-call cleanup (call-log write + missed
 *    notification + session clear), so the log is written even when the
 *    Activity is already dead. The Activity's finishCall and this
 *    service both claim the cleanup through
 *    MagicCallSession.tryClaimEndCleanup(), so the write happens
 *    EXACTLY ONCE — whoever claims first does it, the other skips it.
 * The phase machine (ringing, timer, auto-cut) still lives in the
 * Activity; the service only keeps the session + notification alive
 * and finishes the call off. If the Activity is killed mid-call and
 * the user taps the notification/banner, the Activity restarts and
 * its phase machine resumes from the current phase (see
 * MagicCallActivity.runPhaseMachine).
 */

package com.coolappstore.everdialer.by.svhp.controller.util

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.widget.Toast
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MagicCallService : Service() {

    companion object {
        const val ACTION_START = "com.coolappstore.everdialer.by.svhp.MAGIC_CALL_SERVICE_START"
        const val ACTION_STOP = "com.coolappstore.everdialer.by.svhp.MAGIC_CALL_SERVICE_STOP"

        /** True while the service instance is alive (for diagnostics only). */
        @Volatile
        var isRunning = false
            private set

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, MagicCallService::class.java).setAction(ACTION_START)
                )
            } catch (_: Exception) {
                // Foreground-service start can fail (e.g. background-start
                // restrictions); the Activity still runs the call and owns
                // the legacy cleanup path, so never crash the caller.
            }
        }

        fun stop(context: Context) {
            try {
                context.startService(
                    Intent(context, MagicCallService::class.java).setAction(ACTION_STOP)
                )
            } catch (_: Exception) {
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
    }

    override fun onDestroy() {
        collectJob?.cancel()
        scope.cancel()
        isRunning = false
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                // START_STICKY restart (null intent) lands here too.
                val state = MagicCallSession.state.value
                if (state == null || state.phase == MagicCallPhase.ENDED) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val notification = MagicCallNotifications.build(this, state)
                if (notification == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                try {
                    // Must post within seconds of startForegroundService or
                    // the system kills the service — do it synchronously.
                    startForeground(MagicCallNotifications.NOTIFICATION_ID, notification)
                } catch (_: Exception) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                observeState()
                return START_STICKY
            }
        }
    }

    private fun observeState() {
        if (collectJob?.isActive == true) return
        collectJob = scope.launch {
            MagicCallSession.state.collect { state ->
                if (state == null) {
                    // Session cleared by the Activity's legacy cleanup path —
                    // nothing left to keep alive.
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@collect
                }
                if (state.phase == MagicCallPhase.ENDED) {
                    if (MagicCallSession.tryClaimEndCleanup()) {
                        val result = withContext(Dispatchers.IO) {
                            try {
                                MagicCallLogWriter.write(
                                    applicationContext,
                                    PreferenceManager(applicationContext),
                                    state
                                )
                            } catch (_: Exception) {
                                MagicCallLogWriter.Result(written = false, wasMissed = !state.completed)
                            }
                        }
                        if (!result.written) {
                            Toast.makeText(
                                applicationContext,
                                "Call log not saved — set SmartDialer Pro as default dialer or grant call log permission",
                                Toast.LENGTH_LONG
                            ).show()
                        } else if (result.wasMissed) {
                            MagicCallNotifications.showMissed(applicationContext, state)
                        }
                        MagicCallSession.clear()
                    }
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@collect
                }
                // Live call: keep the ongoing notification fresh (timer,
                // mute/speaker labels) even while the Activity is dead.
                MagicCallNotifications.build(this@MagicCallService, state)?.let { notification ->
                    try {
                        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                            .notify(MagicCallNotifications.NOTIFICATION_ID, notification)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }
}
