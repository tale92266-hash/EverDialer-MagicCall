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
 */

package com.coolappstore.everdialer.by.svhp.controller.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/** Phases of a Magic Call, mirroring the real outgoing-call flow. */
enum class MagicCallPhase { CALLING, RINGING, ONGOING, ENDED }

data class MagicCallState(
    val number: String,
    val displayName: String?,
    val photoUri: String?,
    val targetDurationSec: Int,
    val simSlot: Int,
    val simLabel: String,
    val simColorInt: Int,
    val simHandleId: String?,
    val simComponentName: String?,
    val phase: MagicCallPhase,
    /** Wall-clock time the fake call was started (dialling began). */
    val startedAtMs: Long,
    /** Wall-clock time the call connected (timer starts here). 0 = not connected yet. */
    val connectedAtMs: Long,
    /** Connected seconds elapsed (the timer / log duration). */
    val elapsedSec: Int,
    val muted: Boolean,
    val speaker: Boolean,
    val dtmfDigits: String,
    /** True when the call ran its full chosen duration. */
    val completed: Boolean
)

/**
 * Process-wide holder for the currently running Magic Call. The
 * Activity owns the state machine; the notification actions receiver
 * and MainActivity's Return-to-call banner only read / nudge it through
 * here, so no cross-component IPC is needed.
 */
object MagicCallSession {

    private val _state = MutableStateFlow<MagicCallState?>(null)
    val state: StateFlow<MagicCallState?> = _state.asStateFlow()

    /**
     * End-of-call cleanup gate (v14.2.3): the log write + missed notification
     * must happen EXACTLY ONCE per call, but two owners can observe ENDED —
     * the Activity's finishCall and the foreground service. Whoever claims
     * first does the write; the other skips it. Reset on every start/clear.
     */
    private val endCleanupClaimed = AtomicBoolean(false)

    /** Returns true only for the first caller after a start; false after that. */
    fun tryClaimEndCleanup(): Boolean = endCleanupClaimed.compareAndSet(false, true)

    fun start(target: MagicCallTarget, durationSec: Int) {
        endCleanupClaimed.set(false)
        _state.value = MagicCallState(
            number = target.number,
            displayName = target.displayName,
            photoUri = target.photoUri,
            targetDurationSec = durationSec,
            simSlot = target.simSlot,
            simLabel = target.simLabel,
            simColorInt = target.simColorInt,
            simHandleId = target.simHandleId,
            simComponentName = target.simComponentName,
            phase = MagicCallPhase.CALLING,
            startedAtMs = System.currentTimeMillis(),
            connectedAtMs = 0L,
            elapsedSec = 0,
            muted = false,
            speaker = false,
            dtmfDigits = "",
            completed = false
        )
    }

    fun update(transform: (MagicCallState) -> MagicCallState) {
        _state.value?.let { _state.value = transform(it) }
    }

    fun setPhase(phase: MagicCallPhase) = update { it.copy(phase = phase) }

    fun setConnected(nowMs: Long) = update {
        it.copy(phase = MagicCallPhase.ONGOING, connectedAtMs = nowMs, elapsedSec = 0)
    }

    fun setElapsed(seconds: Int) = update { it.copy(elapsedSec = seconds) }

    fun toggleMute() = update { it.copy(muted = !it.muted) }

    fun toggleSpeaker() = update { it.copy(speaker = !it.speaker) }

    fun appendDtmf(digit: String) = update { it.copy(dtmfDigits = (it.dtmfDigits + digit).takeLast(24)) }

    fun dropLastDtmf() = update { it.copy(dtmfDigits = it.dtmfDigits.dropLast(1)) }

    fun clearDtmf() = update { it.copy(dtmfDigits = "") }

    /** Marks the call ended. [completed] = ran the full chosen duration. */
    fun end(completed: Boolean) = update {
        it.copy(phase = MagicCallPhase.ENDED, completed = completed)
    }

    fun clear() {
        endCleanupClaimed.set(false)
        _state.value = null
    }
}
