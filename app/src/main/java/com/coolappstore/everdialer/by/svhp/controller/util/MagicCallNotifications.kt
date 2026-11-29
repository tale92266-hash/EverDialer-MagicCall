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
 * Ongoing-call notification for a Magic Call. Separate channel and
 * notification id from the real calls (CallService), so the two can
 * never mix. The ringtone is played by MagicCallActivity itself, so
 * this channel is silent — no double ringing.
 */

package com.coolappstore.everdialer.by.svhp.controller.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import com.coolappstore.everdialer.by.svhp.MainActivity
import com.coolappstore.everdialer.by.svhp.R
import com.coolappstore.everdialer.by.svhp.view.screen.MagicCallActivity

object MagicCallNotifications {

    const val CHANNEL_ID = "magic_call_channel"
    const val NOTIFICATION_ID = 4101
    const val MISSED_NOTIFICATION_ID = 4102

    const val ACTION_END = "com.coolappstore.everdialer.by.svhp.MAGIC_CALL_END"
    const val ACTION_MUTE = "com.coolappstore.everdialer.by.svhp.MAGIC_CALL_MUTE"
    const val ACTION_SPEAKER = "com.coolappstore.everdialer.by.svhp.MAGIC_CALL_SPEAKER"

    /**
     * Creates (or upgrades) the channel. v14.2.3: IMPORTANCE_DEFAULT, not
     * LOW — Sam's phone (Vivo/Funtouch) suppresses LOW-importance
     * notifications, so the ongoing call never appeared in the shade and
     * had no status-bar icon. A channel already created as LOW is NOT
     * upgraded by createNotificationChannel, so delete + recreate it when
     * its importance is below DEFAULT. The channel stays silent (no sound
     * / vibration) because the Activity plays the ringtone itself — a
     * DEFAULT channel with a null sound is visible but quiet, exactly
     * like a real ongoing call.
     */
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            if (existing != null && existing.importance >= NotificationManager.IMPORTANCE_DEFAULT) return
            if (existing != null) nm.deleteNotificationChannel(CHANNEL_ID)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Magic Call",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Ongoing Magic Call (simulated outgoing call)"
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(channel)
        } catch (_: Exception) {
        }
    }

    private fun actionIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MagicCallActionReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun openCallIntent(context: Context): PendingIntent {
        val intent = Intent(context, MagicCallActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(
            context, 4101, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Builds the ongoing-call notification for [state], or null on failure.
     * Split out of show() in v14.2.3 so the foreground service can post
     * the exact same notification via startForeground().
     */
    fun build(context: Context, state: MagicCallState): android.app.Notification? {
        ensureChannel(context)
        return try {
            val displayName = state.displayName?.takeIf { it.isNotBlank() } ?: state.number
            val person = Person.Builder().setName(displayName).build()
            val status = when (state.phase) {
                MagicCallPhase.CALLING -> "Calling…"
                MagicCallPhase.RINGING -> "Ringing…"
                MagicCallPhase.ONGOING -> "Magic Call ongoing"
                MagicCallPhase.ENDED -> "Call ended"
            }
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notif_call_default)
                .setContentTitle(displayName)
                .setContentText("${state.simLabel} • $status")
                .setContentIntent(openCallIntent(context))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setStyle(
                    NotificationCompat.CallStyle.forOngoingCall(
                        person,
                        actionIntent(context, ACTION_END, 4111)
                    )
                )
                .addAction(
                    NotificationCompat.Action.Builder(
                        0,
                        if (state.muted) "Unmute" else "Mute",
                        actionIntent(context, ACTION_MUTE, 4112)
                    ).build()
                )
                .addAction(
                    NotificationCompat.Action.Builder(
                        0,
                        if (state.speaker) "Speaker off" else "Speaker",
                        actionIntent(context, ACTION_SPEAKER, 4113)
                    ).build()
                )
            if (state.phase == MagicCallPhase.ONGOING && state.connectedAtMs > 0L) {
                builder.setUsesChronometer(true).setWhen(state.connectedAtMs)
            }
            builder.build()
        } catch (_: Exception) {
            null
        }
    }

    /** Shows / updates the ongoing-call notification for [state]. */
    fun show(context: Context, state: MagicCallState) {
        ensureChannel(context)
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            build(context, state)?.let { nm.notify(NOTIFICATION_ID, it) }
        } catch (_: Exception) {
        }
    }

    /** Simple "missed Magic Call" notification after an early end. */
    fun showMissed(context: Context, state: MagicCallState) {
        ensureChannel(context)
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val displayName = state.displayName?.takeIf { it.isNotBlank() } ?: state.number
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            val pending = PendingIntent.getActivity(
                context, 4102, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notif_call_default)
                .setContentTitle("Missed Magic Call")
                .setContentText(displayName)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
                .build()
            nm.notify(MISSED_NOTIFICATION_ID, notification)
        } catch (_: Exception) {
        }
    }

    fun cancel(context: Context) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIFICATION_ID)
        } catch (_: Exception) {
        }
    }
}

/**
 * Handles the notification's End / Mute / Speaker actions. Only nudges
 * [MagicCallSession]; the Activity observes the session and performs the
 * actual end / UI update / log write.
 */
class MagicCallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val state = MagicCallSession.state.value ?: run {
            MagicCallNotifications.cancel(context)
            return
        }
        when (intent.action) {
            MagicCallNotifications.ACTION_END -> {
                if (state.phase != MagicCallPhase.ENDED) {
                    MagicCallSession.end(completed = false)
                }
            }
            MagicCallNotifications.ACTION_MUTE -> MagicCallSession.toggleMute()
            MagicCallNotifications.ACTION_SPEAKER -> MagicCallSession.toggleSpeaker()
        }
        // Refresh the notification (mute/speaker label) when the call is still going.
        MagicCallSession.state.value?.let { updated ->
            if (updated.phase != MagicCallPhase.ENDED) {
                MagicCallNotifications.show(context, updated)
            }
        }
    }
}
