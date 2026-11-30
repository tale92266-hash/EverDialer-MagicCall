package com.coolappstore.everdialer.by.svhp.controller.util

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.telecom.Call
import android.telecom.TelecomManager

/**
 * CNAP (Calling Name Presentation) — the caller name the carrier sends with an
 * incoming call (TRAI-mandated in India). Local-only: the name comes from the
 * telephony stack, never from the internet, and is stored only on this phone.
 *
 * Three jobs:
 *  1. Validate a raw network name ([cleanCnapName]).
 *  2. Read the live name off a Telecom [Call] ([cnapNameFor]).
 *  3. Keep a small local cache (number -> last CNAP name) so the name survives
 *     for later calls / Recents rows, and write it into the system call-log
 *     row's CACHED_NAME at call end ([saveToCallLog]).
 *
 * Priority everywhere: saved contact name > CNAP name > number > "Unknown".
 * A CNAP name never overwrites a saved contact's name.
 */
object CnapManager {

    const val PREFS_FILE = "cnap_cache"
    private const val KEY_PREFIX = "cnap_"
    private const val MAX_ENTRIES = 500

    /** Words the network may send that are not a real caller name. */
    private val NON_NAMES = setOf(
        "private", "unknown", "unavailable", "withheld", "anonymous",
        "private number", "unknown number", "unknown caller",
        "no caller id", "restricted", "payphone", "not available"
    )

    /** A CNAP name captured live during a call, for the call-end save. */
    data class CapturedCnap(val number: String, val name: String, val callDateMs: Long)

    fun isEnabled(prefs: PreferenceManager): Boolean =
        prefs.getBoolean(PreferenceManager.KEY_CNAP_ENABLED, true)

    /** Cache key: last 10 digits when available, so +91 and plain 10-digit forms match. */
    fun cacheKey(number: String): String {
        val digits = number.filter { it.isDigit() }
        return if (digits.length >= 10) digits.takeLast(10) else digits
    }

    /** Validate a raw CNAP name: null when absent, number-like, or a placeholder word. */
    fun cleanCnapName(raw: String?, number: String): String? {
        val name = raw?.trim().orEmpty()
        if (name.isEmpty()) return null
        if (name.equals(number.trim(), ignoreCase = true)) return null
        val nameDigits = name.filter { it.isDigit() }
        val numberDigits = number.filter { it.isDigit() }
        if (nameDigits.isNotEmpty() && nameDigits == numberDigits) return null
        if (name.lowercase() in NON_NAMES) return null
        return name
    }

    /** CNAP name for a live Telecom Call, or null. Presentation-restricted callers have none. */
    fun cnapNameFor(call: Call): String? {
        return try {
            if (call.details?.handlePresentation == TelecomManager.PRESENTATION_RESTRICTED) return null
            val number = call.details?.handle?.schemeSpecificPart?.let { Uri.decode(it) } ?: ""
            cleanCnapName(call.details?.callerDisplayName, number)
        } catch (_: Throwable) {
            null
        }
    }

    private fun cachePrefs(context: Context) =
        context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    fun putCached(context: Context, number: String, name: String) {
        try {
            val key = KEY_PREFIX + cacheKey(number)
            val sp = cachePrefs(context)
            if (!sp.contains(key) && sp.all.size >= MAX_ENTRIES) {
                // Stay bounded: evict one arbitrary old entry.
                sp.all.keys.firstOrNull { it.startsWith(KEY_PREFIX) }
                    ?.let { sp.edit().remove(it).apply() }
            }
            sp.edit().putString(key, name).apply()
        } catch (_: Throwable) {
        }
    }

    fun getCached(context: Context, number: String): String? {
        return try {
            cachePrefs(context)
                .getString(KEY_PREFIX + cacheKey(number), null)
                ?.takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
    }

    /** Whole cache (cache-key -> name) for bulk lookups, e.g. building the call-log list. */
    fun getAllCached(context: Context): Map<String, String> {
        return try {
            cachePrefs(context).all
                .filterKeys { it.startsWith(KEY_PREFIX) }
                .mapNotNull { (k, v) ->
                    (v as? String)?.takeIf { it.isNotBlank() }
                        ?.let { k.removePrefix(KEY_PREFIX) to it }
                }
                .toMap()
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    fun clearCache(context: Context) {
        try {
            val sp = cachePrefs(context)
            val editor = sp.edit()
            sp.all.keys.filter { it.startsWith(KEY_PREFIX) }.forEach { editor.remove(it) }
            editor.apply()
        } catch (_: Throwable) {
        }
    }

    /**
     * Save the CNAP name into the system call-log row for this call (CACHED_NAME),
     * so the name survives in Recents. Telecom writes the row asynchronously after
     * disconnect, so retry a few times (same pattern as MissedCallDurationStore).
     * Only touches rows whose CACHED_NAME is empty or number-like — a saved
     * contact's name is never overwritten.
     */
    fun saveToCallLog(context: Context, number: String, callDateMs: Long, cnapName: String) {
        val handler = Handler(Looper.getMainLooper())
        val updateWork = Runnable {
            try {
                val values = ContentValues().apply { put(CallLog.Calls.CACHED_NAME, cnapName) }
                val where = "${CallLog.Calls.NUMBER} = ? AND ${CallLog.Calls.DATE} >= ? " +
                    "AND ${CallLog.Calls.DATE} <= ? AND " +
                    "(${CallLog.Calls.CACHED_NAME} IS NULL OR ${CallLog.Calls.CACHED_NAME} = '' " +
                    "OR ${CallLog.Calls.CACHED_NAME} = ?)"
                val args = arrayOf(
                    number,
                    (callDateMs - 5000L).toString(),
                    (callDateMs + 15000L).toString(),
                    number
                )
                val rows = context.contentResolver.update(
                    CallLog.Calls.CONTENT_URI, values, where, args
                )
                if (rows > 0) {
                    // The log list has no CallLog ContentObserver — nudge a refresh so
                    // the name shows without waiting for the next call or app restart.
                    handler.postDelayed({
                        try {
                            org.koin.core.context.GlobalContext.get()
                                .getOrNull<com.coolappstore.everdialer.by.svhp.controller.CallLogViewModel>()
                                ?.refreshLogs()
                        } catch (_: Throwable) {
                        }
                    }, 400)
                }
            } catch (_: Throwable) {
            }
        }
        updateWork.run()
        handler.postDelayed(updateWork, 600)
        handler.postDelayed(updateWork, 1500)
        handler.postDelayed(updateWork, 3000)
    }
}
