/*
 * Ever Dialer - SmartDialer Pro.
 *
 * Copyright (C) 2026 Hari Prabhu and Ever Dialer contributors
 * (https://github.com/hari161008/Ever-Dialer)
 *
 * v14.2.8 — Crash-loop guard (Sam's order, 2026-11-30).
 *
 * Situation: v14.2.5 turned Liquid Glass ON and the app started
 * crashing on open; v14.2.6's Java shader guard did not help; v14.2.7's
 * Java crash reporter wrote NO log at all after a crash. A Java
 * handler that never fires means the crash is NATIVE (RenderThread
 * SIGSEGV in the Adreno driver while drawing the first glass frame —
 * MainActivity already carries a comment that this device family
 * SIGSEGVs on the first RenderThread draw). Java try/catch can never
 * catch that, so the fix is a startup marker, not another try/catch:
 *
 * - markLaunchStarted(): called once per process, as early as possible
 *   (CrashInitProvider, then RivoApp.onCreate as backup). It writes a
 *   marker file to internal storage. If a marker from a PREVIOUS launch
 *   is still there, that launch died before its first frame completed
 *   -> the previous launch crashed natively -> force the glass master
 *   switch OFF (same "rivo_prefs" file PreferenceManager uses) and
 *   leave a marker file in the Download folder so we know the guard
 *   fired. The user can turn glass back ON from Settings; if it
 *   crashes again, the next launch forces it OFF again.
 * - markFirstFrameDone(): called from MainActivity once the first
 *   frame has survived (decorView.postDelayed 2500ms after setContent)
 *   and from onDestroy (normal exit before the delay fires). It
 *   deletes the marker, so a healthy launch never looks like a crash.
 *
 * Design rules (deliberate):
 * - Plain file I/O + SharedPreferences only. NO Koin, NO prefs
 *   helper, NO network, NO heavy init — this runs before
 *   Application.onCreate and must never break startup itself.
 * - Everything is wrapped in try/catch; any failure degrades to
 *   "guard did not run", never to a crash.
 * - The marker lives in internal filesDir (no permission needed,
 *   survives process death, cleared on app-data clear/uninstall).
 * - False-positive note: if the system kills the process within the
 *   first 2.5s (low memory) the marker also stays, and the next launch
 *   forces glass OFF once. That is a safe direction (glass OFF, app
 *   opens) and the user can re-enable it.
 */

package com.coolappstore.everdialer.by.svhp.crash

import android.content.Context
import android.os.Build
import com.coolappstore.everdialer.by.svhp.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean

object StartupGuard {

    /** Marker file left in Download when the guard fires (dex-check key). */
    const val NATIVE_CRASH_MARKER_FILE = "SmartDialer-native-crash-detected.txt"

    private const val MARKER_DIR = "crash-guard"
    private const val MARKER_NAME = "startup-marker"
    private const val PREFS_NAME = "rivo_prefs"
    private const val KEY_LIQUID_GLASS = "liquid_glass_ui"

    /** Only the first call in a process does the check; later calls are no-ops. */
    private val started = AtomicBoolean(false)

    /**
     * Marks this launch as started. Returns true if the previous launch
     * ended before its first frame completed (native crash suspected).
     * Safe to call from both CrashInitProvider and RivoApp.onCreate.
     */
    fun markLaunchStarted(context: Context): Boolean {
        if (!started.compareAndSet(false, true)) return false
        return try {
            val appContext = context.applicationContext
            val marker = File(File(appContext.filesDir, MARKER_DIR), MARKER_NAME)
            val previousCrashed = marker.exists()
            if (previousCrashed) {
                val previousInfo = try {
                    marker.readText(Charsets.UTF_8)
                } catch (_: Throwable) {
                    "(previous marker unreadable)"
                }
                // Force glass OFF so this launch can draw its first frame.
                try {
                    appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit().putBoolean(KEY_LIQUID_GLASS, false).apply()
                } catch (_: Throwable) {
                }
                // Leave evidence in Download so we know the guard fired.
                try {
                    CrashReporter.writeTextFileToDownloads(
                        appContext,
                        NATIVE_CRASH_MARKER_FILE,
                        buildMarkerText(previousInfo)
                    )
                } catch (_: Throwable) {
                }
            }
            // Fresh marker for this launch (overwrites any stale one).
            try {
                marker.parentFile?.mkdirs()
                FileOutputStream(marker).use { out ->
                    out.write(buildMarkerLine().toByteArray(Charsets.UTF_8))
                    out.flush()
                    out.fd.sync()
                }
            } catch (_: Throwable) {
            }
            previousCrashed
        } catch (_: Throwable) {
            false
        }
    }

    /** First frame survived (or normal exit): the launch was healthy. */
    fun markFirstFrameDone(context: Context) {
        try {
            File(File(context.applicationContext.filesDir, MARKER_DIR), MARKER_NAME).delete()
        } catch (_: Throwable) {
        }
    }

    private fun buildMarkerLine(): String {
        val now = Date()
        val isoLocal = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(now)
        return "version=${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
            "started=$isoLocal\n"
    }

    private fun buildMarkerText(previousInfo: String): String {
        val now = Date()
        val isoLocal = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(now)
        val isoUtc = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(now)
        return StringBuilder()
            .appendLine("SmartDialer Pro — native-crash guard fired")
            .appendLine("App: ${BuildConfig.APPLICATION_ID}")
            .appendLine("Version: ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
            .appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            .appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            .appendLine("Time: $isoLocal / $isoUtc")
            .appendLine()
            .appendLine("The previous launch ended before its first frame completed.")
            .appendLine("No Java crash log was written for it, so the crash is")
            .appendLine("almost certainly NATIVE (RenderThread / Adreno GPU driver")
            .appendLine("while drawing the first Liquid Glass frame).")
            .appendLine("Liquid Glass has been forced OFF for this launch so the")
            .appendLine("app can open. You can turn it back ON from Settings >")
            .appendLine("Liquid Glass; if it crashes again, the next launch will")
            .appendLine("force it OFF again.")
            .appendLine()
            .appendLine("--- previous launch marker ---")
            .append(previousInfo)
            .toString()
    }
}
