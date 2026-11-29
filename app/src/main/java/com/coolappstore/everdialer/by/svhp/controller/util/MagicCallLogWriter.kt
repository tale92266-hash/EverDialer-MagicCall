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
 * Writes a finished Magic Call into the SYSTEM call log so it looks like
 * a real outgoing call in Ever Dialer's Calls tab and in any other dialer
 * app — the same realism the old Dialar MagicLogHelper provided.
 * Completed call = OUTGOING, ended early = MISSED (duration 0).
 */

package com.coolappstore.everdialer.by.svhp.controller.util

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.CallLog
import android.provider.ContactsContract
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class MagicCallLastEntry(
    val number: String = "",
    val name: String? = null,
    val date: Long = 0L,
    val durationSec: Int = 0,
    val completed: Boolean = false
)

object MagicCallLogWriter {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    data class Result(val written: Boolean, val wasMissed: Boolean)

    /** Resolves a contact name + photo for [number], or nulls when unknown. */
    fun lookupContact(context: Context, number: String): Pair<String?, String?> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) return null to null
        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(number)
            )
            context.contentResolver.query(
                uri,
                arrayOf(
                    ContactsContract.PhoneLookup.DISPLAY_NAME,
                    ContactsContract.PhoneLookup.PHOTO_URI,
                    ContactsContract.PhoneLookup.TYPE
                ),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
                    val photoIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup.PHOTO_URI)
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    val photo = if (photoIdx >= 0) cursor.getString(photoIdx) else null
                    return name to photo
                }
                null to null
            } ?: (null to null)
        } catch (_: Exception) {
            null to null
        }
    }

    /**
     * Writes the log entry. Returns [Result.written] = false when the app
     * is not the default dialer and WRITE_CALL_LOG is not granted (the
     * caller then shows a hint instead of failing silently).
     */
    fun write(context: Context, prefs: PreferenceManager, state: MagicCallState): Result {
        val wasMissed = !state.completed
        val type = if (wasMissed) CallLog.Calls.MISSED_TYPE else CallLog.Calls.OUTGOING_TYPE
        val durationSec = if (wasMissed) 0 else state.elapsedSec.coerceAtLeast(0)

        // Remember it for Settings > Magic Call ("last Magic Call") either way.
        try {
            val last = MagicCallLastEntry(
                number = state.number,
                name = state.displayName,
                date = state.startedAtMs,
                durationSec = durationSec,
                completed = state.completed
            )
            prefs.setString(PreferenceManager.KEY_MAGIC_CALL_LAST, json.encodeToString(last))
        } catch (_: Exception) {
        }

        val canWrite = DefaultDialerManager.isDefaultDialer(context) ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED
        if (!canWrite) return Result(written = false, wasMissed = wasMissed)

        val (contactName, contactPhoto) = lookupContact(context, state.number)
        val name = state.displayName?.takeIf { it.isNotBlank() } ?: contactName
        val photo = state.photoUri ?: contactPhoto
        val countryIso = try {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            tm?.networkCountryIso?.uppercase().orEmpty()
        } catch (_: Exception) {
            ""
        }

        fun fullValues(): ContentValues = ContentValues().apply {
            put(CallLog.Calls.NUMBER, state.number)
            put(CallLog.Calls.DATE, state.startedAtMs)
            put(CallLog.Calls.DURATION, durationSec.toLong())
            put(CallLog.Calls.TYPE, type)
            put(CallLog.Calls.CACHED_NAME, name)
            put(CallLog.Calls.CACHED_NUMBER_TYPE, android.provider.ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
            if (!photo.isNullOrBlank()) put(CallLog.Calls.CACHED_PHOTO_URI, photo)
            if (!state.simHandleId.isNullOrBlank()) {
                put(CallLog.Calls.PHONE_ACCOUNT_ID, state.simHandleId)
            }
            if (!state.simComponentName.isNullOrBlank()) {
                put(CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME, state.simComponentName)
            }
            put(CallLog.Calls.FEATURES, CallLog.Calls.FEATURES_HD_CALL)
            if (countryIso.isNotBlank()) put(CallLog.Calls.GEOCODED_LOCATION, countryIso)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !wasMissed) {
                // Simulated data usage, ~1.6 KB per connected second (old Dialar figure).
                put(CallLog.Calls.DATA_USAGE, (durationSec * 1600L))
            }
        }

        fun coreValues(): ContentValues = ContentValues().apply {
            put(CallLog.Calls.NUMBER, state.number)
            put(CallLog.Calls.DATE, state.startedAtMs)
            put(CallLog.Calls.DURATION, durationSec.toLong())
            put(CallLog.Calls.TYPE, type)
        }

        return try {
            val uri = context.contentResolver.insert(CallLog.Calls.CONTENT_URI, fullValues())
            if (uri != null) return Result(written = true, wasMissed = wasMissed)
            // Full insert silently failed — retry with core columns only.
            val retry = context.contentResolver.insert(CallLog.Calls.CONTENT_URI, coreValues())
            Result(written = retry != null, wasMissed = wasMissed)
        } catch (_: Exception) {
            try {
                val retry = context.contentResolver.insert(CallLog.Calls.CONTENT_URI, coreValues())
                Result(written = retry != null, wasMissed = wasMissed)
            } catch (_: Exception) {
                Result(written = false, wasMissed = wasMissed)
            }
        }
    }

    fun loadLast(prefs: PreferenceManager): MagicCallLastEntry? {
        val raw = prefs.getString(PreferenceManager.KEY_MAGIC_CALL_LAST, null) ?: return null
        return try {
            json.decodeFromString<MagicCallLastEntry>(raw)
        } catch (_: Exception) {
            null
        }
    }
}
