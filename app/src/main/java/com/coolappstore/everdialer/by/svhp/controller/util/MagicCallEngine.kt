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
 * Magic Call is the OUTGOING simulated call (SmartDialer2 "Magic Call",
 * same behaviour adapted to Ever Dialer). It is deliberately separate
 * from the existing INCOMING "Fake Call" scheduler (FakeCallManager /
 * FakeCallConnectionService): no Telecom call is ever placed, no alarm
 * is scheduled, and none of the incoming Fake Call files are touched.
 * A Magic Call starts instantly, shows a dedicated fake in-call screen
 * (MagicCallActivity), and writes a real entry into the system call log
 * when it ends (see MagicCallLogWriter).
 */

package com.coolappstore.everdialer.by.svhp.controller.util

import android.content.Context
import android.content.Intent
import android.telecom.PhoneAccountHandle
import android.widget.Toast
import com.coolappstore.everdialer.by.svhp.view.screen.MagicCallActivity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random

/**
 * One Magic Call option from the sheet, in the exact order the sheet shows them.
 * Duration bands are the ones Sam confirmed for SmartDialer2 v2
 * (15s = 1-15, 30s = 16-30, 45s = 31-46, 1m30s = 61-89).
 */
enum class MagicCallOption {
    TWO_MINUTE, GENUINE, SEC_15, SEC_30, SEC_45, MIN_90, SMART_RANDOM
}

/** Ambient presets. "traffic" is the default (same as SmartDialer2). */
object MagicCallAmbientPreset {
    const val TRAFFIC = "traffic"
    const val AIRPORT = "airport"
    const val OFFICE = "office"
    const val OFF = "off"
    val ALL = listOf(TRAFFIC, AIRPORT, OFFICE, OFF)
    fun label(preset: String): String = when (preset) {
        AIRPORT -> "Airport"
        OFFICE -> "Office"
        OFF -> "Off"
        else -> "Traffic"
    }
}

/**
 * Per-day pool of already-used durations, so the same length never
 * repeats until the pool for a band is exhausted, with a 3-6s gap from
 * the previous duration (same idea as the old Dialar tracker).
 */
@Serializable
data class MagicCallUsedPool(
    val day: String = "",
    val used: List<Int> = emptyList(),
    val lastDuration: Int = 0,
    val longStreak: Int = 0
)

data class MagicCallTarget(
    val number: String,
    val displayName: String?,
    val photoUri: String?,
    /** 0 = SIM 1, 1 = SIM 2 (the SIM shown on screen and written to the log). */
    val simSlot: Int,
    val simLabel: String,
    val simColorInt: Int,
    val simHandleId: String?,
    val simComponentName: String?
)

object MagicCallEngine {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun loadPool(prefs: PreferenceManager): MagicCallUsedPool {
        val raw = prefs.getString(PreferenceManager.KEY_MAGIC_CALL_USED, null) ?: return MagicCallUsedPool()
        return try {
            val pool = json.decodeFromString<MagicCallUsedPool>(raw)
            if (pool.day == todayKey()) pool else MagicCallUsedPool(day = todayKey())
        } catch (_: Exception) {
            MagicCallUsedPool(day = todayKey())
        }
    }

    private fun savePool(prefs: PreferenceManager, pool: MagicCallUsedPool) {
        prefs.setString(PreferenceManager.KEY_MAGIC_CALL_USED, json.encodeToString(pool))
    }

    /** Picks a duration inside [minSec]..[maxSec] that was not used today yet. */
    fun pickFromBand(prefs: PreferenceManager, minSec: Int, maxSec: Int): Int {
        val pool = loadPool(prefs)
        val gap = Random.nextInt(3, 7) // 3-6s away from the previous duration
        val candidates = (minSec..maxSec).filter { d ->
            d !in pool.used && abs(d - pool.lastDuration) >= gap
        }
        val picked = (candidates.ifEmpty { (minSec..maxSec).toList() }).random()
        val used = (pool.used + picked).takeLast(200)
        val isLong = picked >= 61
        savePool(
            prefs,
            pool.copy(
                day = todayKey(), used = used, lastDuration = picked,
                longStreak = if (isLong) pool.longStreak + 1 else 0
            )
        )
        return picked
    }

    /** Resolves an option to a concrete connected-time duration in seconds. */
    fun resolveDuration(prefs: PreferenceManager, option: MagicCallOption): Int {
        return when (option) {
            MagicCallOption.TWO_MINUTE -> 120
            MagicCallOption.SEC_15 -> pickFromBand(prefs, 1, 15)
            MagicCallOption.SEC_30 -> pickFromBand(prefs, 16, 30)
            MagicCallOption.SEC_45 -> pickFromBand(prefs, 31, 46)
            MagicCallOption.MIN_90 -> pickFromBand(prefs, 61, 89)
            MagicCallOption.SMART_RANDOM -> {
                val pool = loadPool(prefs)
                // 75% long / 15% mid / 10% short — but after 4 long calls in a
                // row, bias away from long so the pattern is not obvious.
                val roll = Random.nextInt(100)
                val band = when {
                    pool.longStreak >= 4 -> if (roll < 50) 31..47 else 1..15
                    roll < 75 -> 61..90
                    roll < 90 -> 31..47
                    else -> 1..15
                }
                pickFromBand(prefs, band.first, band.last)
            }
            MagicCallOption.GENUINE -> 0 // no fake call; the real call flow runs instead
        }
    }

    /**
     * Resolves which SIM to DISPLAY (and write to the log). The fake call
     * never uses a real SIM — this is display/log realism only.
     *
     * Precedence (v14.2.3, Sam's order — the sheet has SIM 1 / SIM 2 chips):
     * 1. [simSlotOverride] (>= 0) — the chip the user just tapped in the sheet.
     * 2. The saved Magic Call SIM ([PreferenceManager.KEY_MAGIC_CALL_SIM],
     *    slot int, -1 = unset) — the sheet persists every tap immediately,
     *    so the last chosen SIM sticks for the next fake call too.
     * 3. The old logic: KEY_DEFAULT_SIM (1 = SIM 1, 2 = SIM 2, 3 = from call
     *    log, 0 = ask every time -> last used, else SIM 1).
     * KEY_DEFAULT_SIM is NEVER overwritten by the Magic Call choice.
     */
    fun resolveTarget(context: Context, prefs: PreferenceManager, number: String, displayName: String?, photoUri: String?, simSlotOverride: Int = -1): MagicCallTarget {
        val accounts = try {
            getOrderedSimAccounts(context)
        } catch (_: Exception) {
            emptyList()
        }
        val savedMagicSim = try {
            prefs.getInt(PreferenceManager.KEY_MAGIC_CALL_SIM, -1)
        } catch (_: Exception) {
            -1
        }
        val defaultSim = try {
            prefs.getInt(PreferenceManager.KEY_DEFAULT_SIM, 0)
        } catch (_: Exception) {
            0
        }
        val lastUsed = try {
            prefs.getInt(PreferenceManager.KEY_LAST_USED_SIM_GLOBAL, 0)
        } catch (_: Exception) {
            0
        }
        val wantedSlot = when {
            simSlotOverride >= 0 && accounts.any { it.slotIndex == simSlotOverride } -> simSlotOverride
            savedMagicSim >= 0 && accounts.any { it.slotIndex == savedMagicSim } -> savedMagicSim
            else -> when (defaultSim) {
                1 -> 0
                2 -> 1
                3 -> when (lastUsed) { // "SIM from call log" — best effort: last used
                    1 -> 0
                    2 -> 1
                    else -> 0
                }
                else -> when (lastUsed) { // 0 = ask every time -> last used, else SIM 1
                    1 -> 0
                    2 -> 1
                    else -> 0
                }
            }
        }
        val account = accounts.find { it.slotIndex == wantedSlot }
            ?: accounts.firstOrNull()
        val slot = account?.slotIndex ?: 0
        return MagicCallTarget(
            number = number,
            displayName = displayName,
            photoUri = photoUri,
            simSlot = slot,
            simLabel = account?.displayName ?: "SIM ${slot + 1}",
            simColorInt = account?.colorInt ?: if (slot == 0) PreferenceManager.DEFAULT_SIM1_COLOR else PreferenceManager.DEFAULT_SIM2_COLOR,
            simHandleId = account?.handle?.id,
            simComponentName = account?.handle?.componentName?.flattenToString()
        )
    }

    /**
     * Starts the fake in-call screen. Callers must have validated [number] first.
     *
     * v14.2.3 (Sam's order — Back must not kill the call): the session is
     * started HERE, before the Activity exists, and the foreground service
     * is started immediately — so the session + ongoing notification exist
     * independently of the Activity. If the system later kills the
     * backgrounded Activity, the service keeps the call alive and the
     * Return-to-call banner + notification still work.
     */
    fun startMagicCall(context: Context, target: MagicCallTarget, durationSec: Int) {
        MagicCallSession.start(target, durationSec)
        MagicCallService.start(context)
        val intent = Intent(context, MagicCallActivity::class.java).apply {
            putExtra(MagicCallActivity.EXTRA_NUMBER, target.number)
            putExtra(MagicCallActivity.EXTRA_DISPLAY_NAME, target.displayName)
            putExtra(MagicCallActivity.EXTRA_PHOTO_URI, target.photoUri)
            putExtra(MagicCallActivity.EXTRA_DURATION_SEC, durationSec)
            putExtra(MagicCallActivity.EXTRA_SIM_SLOT, target.simSlot)
            putExtra(MagicCallActivity.EXTRA_SIM_LABEL, target.simLabel)
            putExtra(MagicCallActivity.EXTRA_SIM_COLOR, target.simColorInt)
            putExtra(MagicCallActivity.EXTRA_SIM_HANDLE_ID, target.simHandleId)
            putExtra(MagicCallActivity.EXTRA_SIM_COMPONENT, target.simComponentName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /** Entry helper for the dialpad button: empty number shows the toast, else the sheet opens. */
    fun hasNumber(number: String): Boolean = number.isNotBlank()

    fun showEmptyNumberToast(context: Context) {
        Toast.makeText(context, "Please enter a valid number first", Toast.LENGTH_SHORT).show()
    }

    /** The PhoneAccountHandle for [target], if the account still exists. */
    fun handleForTarget(context: Context, target: MagicCallTarget): PhoneAccountHandle? {
        if (target.simHandleId.isNullOrBlank()) return null
        return try {
            getOrderedSimAccounts(context).find { it.handle.id == target.simHandleId }?.handle
        } catch (_: Exception) {
            null
        }
    }
}
