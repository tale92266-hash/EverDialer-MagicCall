/*
 * Ever Dialer - SmartDialer Pro.
 *
 * Copyright (C) 2026 Hari Prabhu and Ever Dialer contributors
 * (https://github.com/hari161008/Ever-Dialer)
 *
 * v14.2.7 — Crash reporter init (Sam's order, 2026-11-30).
 *
 * Android creates ContentProviders BEFORE Application.onCreate, so
 * installing the uncaught-exception handler here captures even a
 * crash inside RivoApp.onCreate or the very first frame — a handler
 * installed in onCreate would be too late for those. The provider
 * also runs StartupGuard.markLaunchStarted() here (v14.2.8): the
 * startup marker must be written before ANY app code that could
 * crash natively, otherwise a first-frame RenderThread SIGSEGV
 * would leave no trace at all. Declared in AndroidManifest.xml with
 * a high android:initOrder so it runs before any other provider.
 */

package com.coolappstore.everdialer.by.svhp.crash

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri

class CrashInitProvider : ContentProvider() {

    override fun onCreate(): Boolean {
        return try {
            context?.let {
                CrashReporter.install(it)
                // v14.2.8 — crash-loop guard: write the startup marker
                // before any app code runs. If the previous launch died
                // before its first frame (native crash), this forces
                // Liquid Glass OFF for this launch. Must never break
                // startup: StartupGuard swallows its own failures.
                StartupGuard.markLaunchStarted(it)
                // v14.2.9 — phase tracking: record the live glass state
                // at the earliest possible moment, so the next marker
                // proves whether glass was ON or OFF when a crash hit.
                StartupGuard.recordPhase(it, "provider " + StartupGuard.readGlassState(it))
            }
            true
        } catch (_: Throwable) {
            // A reporter that fails to install must never break startup.
            true
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<String>?
    ): Int = 0
}
