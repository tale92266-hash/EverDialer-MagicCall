/*
 * Ever Dialer - An open-source Material You Phone and SMS replacement app.
 *
 * Based on / Forked from RivoPhoneApp by Grinch_ (https://github.com/user-grinch/RivoPhoneApp)
 * Copyright (C) 2025-2026 RivoPhone Project.
 * Copyright (C) 2026 Hari Prabhu and Ever Dialer contributors (https://github.com/hari161008/Ever-Dialer)
 *
 * Modified from RivoPhoneApp (initial fork July 2026; modified 2026).
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.coolappstore.everdialer.by.svhp

import android.app.Application
import android.content.Context
import com.coolappstore.everdialer.by.svhp.controller.util.PreferenceManager
import com.coolappstore.everdialer.by.svhp.feature.AppFeatures
import com.coolappstore.everdialer.by.svhp.view.screen.settings.applyIcon
import com.coolappstore.everdialer.by.svhp.view.screen.settings.buildIcons
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class RivoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // v14.2.9 — phase tracking: record that Application.onCreate
        // started (the phase file is what the next guard-fire marker
        // reads to prove how far the previous launch got).
        try {
            com.coolappstore.everdialer.by.svhp.crash.StartupGuard.recordPhase(this, "app-oncreate")
        } catch (_: Throwable) {
        }
        // v14.2.9 — 1428 migration moved to the TOP of onCreate (it was
        // after AppFeatures.init/startKoin/restoreSavedAppIcon in
        // v14.2.8). Sam's v14.2.8 first launch crashed even though this
        // migration turns glass OFF — code review proved the old order
        // still ran before any Activity, but moving it first removes
        // the whole class of "something read glass state before the
        // migration" doubts: from here on, every reader sees OFF.
        // commit() (not apply()): the write must be on disk before
        // anything else runs — a native crash before an async apply()
        // flushes would leave glass ON in the stored prefs.
        try {
            val sp = getSharedPreferences("rivo_prefs", Context.MODE_PRIVATE)
            if (!sp.getBoolean(PreferenceManager.KEY_LIQUID_GLASS_TEST_1428, false)) {
                sp.edit()
                    .putBoolean(PreferenceManager.KEY_LIQUID_GLASS, false)
                    .putBoolean(PreferenceManager.KEY_LIQUID_GLASS_TEST_1428, true)
                    .commit()
            }
            com.coolappstore.everdialer.by.svhp.crash.StartupGuard.recordPhase(
                this,
                "migration-done " + com.coolappstore.everdialer.by.svhp.crash.StartupGuard.readGlassState(this)
            )
        } catch (_: Throwable) {
        }
        // v14.2.8 — crash-loop guard backup (CrashInitProvider already
        // ran it; this call is a no-op in that case, and covers the
        // provider ever failing to run).
        try {
            com.coolappstore.everdialer.by.svhp.crash.StartupGuard.markLaunchStarted(this)
        } catch (_: Throwable) {
        }
        AppFeatures.init(this)
        startKoin {
            androidContext(this@RivoApp)
            modules(appModule)
        }
        restoreSavedAppIcon()
        try {
            val appLang = PreferenceManager(this).getAppLanguage()
            com.coolappstore.everdialer.by.svhp.controller.util.AppLanguageManager.applyLocale(this, appLang, recreateActivity = false)
        } catch (_: Throwable) {}
        com.coolappstore.everdialer.by.svhp.controller.FakeCallConnectionService.ensureRegistered(this)
        initMissedCallBadgeObserver()
    }

    private fun initMissedCallBadgeObserver() {
        try {
            if (androidx.core.content.ContextCompat.checkSelfPermission(this, android.Manifest.permission.READ_CALL_LOG) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                contentResolver.registerContentObserver(
                    android.provider.CallLog.Calls.CONTENT_URI,
                    true,
                    object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
                        override fun onChange(selfChange: Boolean) {
                            com.coolappstore.everdialer.by.svhp.controller.util.MissedCallBadgeManager.updateBadge(this@RivoApp)
                        }
                    }
                )
                com.coolappstore.everdialer.by.svhp.controller.util.MissedCallBadgeManager.updateBadge(this)
            }
        } catch (_: Throwable) {}
    }

    private fun restoreSavedAppIcon() {
        try {
            val prefs = PreferenceManager(this)
            val savedKey = prefs.getString(com.coolappstore.everdialer.by.svhp.view.screen.settings.KEY_SELECTED_APP_ICON, "default") ?: "default"
            val icons = buildIcons(this)
            val entry = icons.find { it.key == savedKey } ?: icons.first()
            applyIcon(this, prefs, entry)
        } catch (_: Exception) {}
    }
}
