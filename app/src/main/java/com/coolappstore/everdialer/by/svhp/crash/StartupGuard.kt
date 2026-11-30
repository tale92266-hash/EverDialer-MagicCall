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
 *   is still there, that launch died without a clean exit (no onStop /
 *   onDestroy ran — most likely a native crash while in the foreground)
 *   -> the previous launch crashed natively -> force the glass master
 *   switch OFF (same "rivo_prefs" file PreferenceManager uses) and
 *   leave a marker file in the Download folder so we know the guard
 *   fired. The user can turn glass back ON from Settings; if it
 *   crashes again, the next launch forces it OFF again.
 * - markCleanExit() (v14.2.10; markFirstFrameDone() delegates to it):
 *   called from onStop (app backgrounded) and onDestroy (activity
 *   finished) — the ONLY places the marker is cleared. There is no
 *   timer anymore: a foreground native crash at any time must leave
 *   the marker. Re-armed by rearmMarkerIfGlassOn() from onResume /
 *   onCreate of glass-capable activities whenever glass is ON.
 *
 * Design rules (deliberate):
 * - Plain file I/O + SharedPreferences only. NO Koin, NO prefs
 *   helper, NO network, NO heavy init — this runs before
 *   Application.onCreate and must never break startup itself.
 * - Everything is wrapped in try/catch; any failure degrades to
 *   "guard did not run", never to a crash.
 * - The marker lives in internal filesDir (no permission needed,
 *   survives process death, cleared on app-data clear/uninstall).
 * - False-positive note: if the system SIGKILLs a backgrounded
 *   process (low memory — no onStop runs) the marker also stays,
 *   and the next launch forces glass OFF once. That is a safe
 *   direction (glass OFF, app opens) and the user can re-enable it.
 *
 * v14.2.10 — marker lifecycle (Sam's exact repro, 2026-11-30): the
 * 2.5s delayed clear is GONE. It was the hole: the marker was
 * cleared 2.5s after setContent, so a native glass crash AFTER
 * that window (user turns glass ON in Settings, presses Back,
 * crash) left NO marker, and the next launch had no guard
 * protection at all — Sam needed THREE launches to recover.
 * The marker is now cleared ONLY on a clean exit — onStop
 * (app backgrounded) or onDestroy (activity finished) — and
 * re-armed onResume whenever the glass master is ON. A
 * foreground native crash at ANY time therefore leaves the
 * marker, and the very next launch forces glass OFF. A clean
 * background/exit still clears it, so healthy sessions never
 * look like crashes. (Known trade-off, same as before: if the
 * system SIGKILLs a backgrounded process, no onStop runs and
 * the next launch forces glass OFF once — safe direction.)
 * Glass-capable activities re-arm the marker on resume/create
 * (MainActivity, MagicCallActivity) so a recreation or a
 * cross-activity switch cannot silently drop the protection.
 *
 * v14.2.14 — false-positive fix (Sam's marker #9, 2026-11-30):
 * an app update kills the old process without a clean exit, so the
 * first launch of the NEW version found a stale marker and fired
 * the guard for a crash that never happened (marker #9: previous
 * version 14.2.11, phases stopped before any activity was ever
 * created, 27-min gap — the update install stopped the old
 * process). Two fixes: (1) version-mismatch = update, not a
 * crash — if the marker's version code differs from this build's,
 * the marker is cleared silently, glass is NOT forced OFF, and no
 * crash file is written (a clearly-labelled update NOTE file is
 * written to Download instead, so nobody mistakes it for a
 * crash). Same treatment when the previous launch never reached
 * any UI (no activity-oncreate phase) while glass was already OFF
 * — that cannot be a foreground glass crash; it is an update, a
 * system kill, or a force-stop of a process that never drew.
 * A real guard fire still needs: same version + no clean exit,
 * and glass ON (or UI reached) — the v14.2.10 1-launch recovery
 * is unchanged. (2) Phase log is per-launch: markLaunchStarted
 * clears the phase file after capturing the previous launch's
 * phases, so the next marker shows ONLY the launch it belongs to
 * (marker #10 mixed 17:29 + 17:56 phases because the log
 * accumulated across launches).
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

    /**
     * v14.2.14 — note file left in Download when a stale marker turns
     * out NOT to be a crash (app update, or a process that died before
     * any UI). Deliberately a DIFFERENT name from the crash marker so
     * nobody mistakes it for one (dex-check key).
     */
    const val UPDATE_NOTE_FILE = "SmartDialer-app-updated.txt"

    private const val MARKER_DIR = "crash-guard"
    private const val MARKER_NAME = "startup-marker"
    private const val PHASE_NAME = "startup-phase"
    private const val PREFS_NAME = "rivo_prefs"
    private const val KEY_LIQUID_GLASS = "liquid_glass_ui"
    private const val KEY_LIQUID_GLASS_TEST_1428 = "liquid_glass_test_1428_done"
    // v14.2.11 — per-effect isolation test toggles (same string values
    // as PreferenceManager; StartupGuard deliberately avoids Koin).
    private const val KEY_LG_TEST_BLUR = "liquid_glass_test_blur"
    private const val KEY_LG_TEST_HIGHLIGHT = "liquid_glass_test_highlight"
    private const val KEY_LG_TEST_LENS = "liquid_glass_test_lens"

    /** Only the first call in a process does the check; later calls are no-ops. */
    private val started = AtomicBoolean(false)

    /**
     * Live glass state, read straight from SharedPreferences (no cached
     * helper, no Koin): "master=false 1428=true test[blur=false
     * highlight=false lens=false]". Used in the phase log and in the
     * Download marker file so the next marker proves whether glass was
     * ON or OFF — and WHICH isolation-test effect was ON — when the
     * crash happened.
     */
    fun readGlassState(context: Context): String {
        return try {
            val sp = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            "master=${sp.getBoolean(KEY_LIQUID_GLASS, false)} " +
                "1428=${sp.getBoolean(KEY_LIQUID_GLASS_TEST_1428, false)} " +
                "test[blur=${sp.getBoolean(KEY_LG_TEST_BLUR, false)} " +
                "highlight=${sp.getBoolean(KEY_LG_TEST_HIGHLIGHT, false)} " +
                "lens=${sp.getBoolean(KEY_LG_TEST_LENS, false)}]"
        } catch (_: Throwable) {
            "master=? 1428=? test[?]"
        }
    }

    /**
     * v14.2.9 — appends one "time phase" line to the phase file
     * (append + fsync). Call at every startup milestone so the next
     * guard-fire marker can say exactly how far the previous launch
     * got. Plain file I/O only; never throws.
     */
    fun recordPhase(context: Context, phase: String) {
        try {
            val file = File(File(context.applicationContext.filesDir, MARKER_DIR), PHASE_NAME)
            file.parentFile?.mkdirs()
            val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS z", Locale.US).format(Date())
            FileOutputStream(file, true).use { out ->
                out.write("$now $phase\n".toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
        } catch (_: Throwable) {
        }
    }

    /** Whole phase file as text, or a placeholder when nothing was recorded. */
    fun readPhase(context: Context): String {
        return try {
            val file = File(File(context.applicationContext.filesDir, MARKER_DIR), PHASE_NAME)
            if (!file.exists()) return "(no phase recorded)"
            file.readText(Charsets.UTF_8).trim().ifEmpty { "(no phase recorded)" }
        } catch (_: Throwable) {
            "(phase unreadable)"
        }
    }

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
            var previousCrashed = marker.exists()
            if (previousCrashed) {
                val previousInfo = try {
                    marker.readText(Charsets.UTF_8)
                } catch (_: Throwable) {
                    "(previous marker unreadable)"
                }
                // v14.2.9 — capture the evidence BEFORE overwriting the
                // marker: live glass state + how far the previous launch
                // got (phase file). This is what makes the next marker
                // decisive about glass ON/OFF at crash time.
                val glassState = readGlassState(appContext)
                val phaseInfo = readPhase(appContext)
                // v14.2.14 — false-positive check BEFORE any force-OFF.
                // (1) App update: the marker's version code differs
                // from this build's — the update install killed the
                // old process without a clean exit. That is not a
                // crash (marker #9). (2) Died before any UI: no
                // activity-oncreate phase while glass was already OFF
                // — that cannot be a foreground glass crash; it is an
                // update, a system kill, or a force-stop of a process
                // that never drew. Both cases: clear silently, force
                // NOTHING off, write NO crash file — only a
                // clearly-labelled note so nobody mistakes it for a
                // crash. A real guard fire still needs same version
                // + no clean exit, with glass ON or UI reached.
                val previousVersionCode = parseMarkerVersionCode(previousInfo)
                val isUpdate = previousVersionCode != null &&
                    previousVersionCode != BuildConfig.VERSION_CODE
                val reachedUi = phaseInfo.contains("activity-oncreate")
                val glassMasterOn = glassState.contains("master=true")
                if (isUpdate || (!reachedUi && !glassMasterOn)) {
                    val reason = if (isUpdate) {
                        "the app was UPDATED from version code " +
                            "$previousVersionCode to ${BuildConfig.VERSION_CODE} " +
                            "— the update install stopped the old process " +
                            "before it could exit cleanly"
                    } else {
                        "the previous launch ended before any UI was drawn " +
                            "(no activity was ever created) while Liquid Glass " +
                            "was already OFF — an app update, a system kill, " +
                            "or a force-stop of a process that never drew"
                    }
                    try {
                        CrashReporter.writeTextFileToDownloads(
                            appContext,
                            UPDATE_NOTE_FILE,
                            buildUpdateNoteText(previousInfo, glassState, phaseInfo, reason)
                        )
                    } catch (_: Throwable) {
                    }
                    // Not a crash: the guard does not fire.
                    previousCrashed = false
                } else {
                    // Force glass OFF so this launch can draw its first frame.
                    // commit() (not apply()): the write must be on disk
                    // before anything else runs — if this process also dies
                    // before an async apply() flushes, the next launch would
                    // read glass ON again.
                    try {
                        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                            .edit().putBoolean(KEY_LIQUID_GLASS, false).commit()
                    } catch (_: Throwable) {
                    }
                    // Leave evidence in Download so we know the guard fired.
                    try {
                        CrashReporter.writeTextFileToDownloads(
                            appContext,
                            NATIVE_CRASH_MARKER_FILE,
                            buildMarkerText(previousInfo, glassState, phaseInfo)
                        )
                    } catch (_: Throwable) {
                    }
                }
            }
            // v14.2.14 — phase log is per-launch: the old phases
            // belong to the previous launch and were just captured
            // above (or there was no stale marker at all), so clear
            // the file now — unconditionally, so even a phase file
            // left over by a markCleanExit window cannot leak into
            // this launch. This launch's phases (the provider
            // records "provider ..." right after this call) start
            // from a clean file instead of appending to the previous
            // launch's log (marker #10 mixed two launches' phases).
            try {
                File(File(appContext.filesDir, MARKER_DIR), PHASE_NAME).delete()
            } catch (_: Throwable) {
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

    /**
     * v14.2.10 — re-arms the startup marker whenever a glass-capable
     * activity comes to the foreground with the glass master ON.
     * Called from onResume/onCreate (MainActivity, MagicCallActivity).
     * The provider already wrote a marker at process start; this
     * covers the cases where it was legitimately cleared mid-process
     * — activity recreation, or MainActivity's onStop firing when
     * another activity (e.g. the call screen) comes up. No guard-fire
     * check here, no Download file — just (re)write the marker so a
     * later native crash in this session is caught. Never throws.
     */
    fun rearmMarkerIfGlassOn(context: Context) {
        try {
            val appContext = context.applicationContext
            val sp = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (!sp.getBoolean(KEY_LIQUID_GLASS, false)) return
            val marker = File(File(appContext.filesDir, MARKER_DIR), MARKER_NAME)
            marker.parentFile?.mkdirs()
            FileOutputStream(marker).use { out ->
                out.write(buildMarkerLine().toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
        } catch (_: Throwable) {
        }
    }

    /** First frame survived (or normal exit): the launch was healthy. */
    fun markFirstFrameDone(context: Context) {
        markCleanExit(context)
    }

    /**
     * v14.2.10 — clean exit: the session ended WITHOUT a crash, so
     * delete the marker (and the phase log, which belongs to the same
     * launch). Called from onStop (app backgrounded) and onDestroy
     * (activity finished). The old 2.5s delayed clear is gone — see
     * the class comment: a timer cannot tell a healthy session from
     * a crash that simply came later than 2.5s.
     */
    fun markCleanExit(context: Context) {
        try {
            val dir = File(context.applicationContext.filesDir, MARKER_DIR)
            File(dir, MARKER_NAME).delete()
            // v14.2.9 — phase log belongs to the same launch; a healthy
            // launch must not leave stale phases for the next one.
            File(dir, PHASE_NAME).delete()
        } catch (_: Throwable) {
        }
    }

    private fun buildMarkerLine(): String {
        val now = Date()
        val isoLocal = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(now)
        return "version=${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
            "started=$isoLocal\n"
    }

    /**
     * v14.2.14 — version code out of a marker line
     * ("version=14.2.11 (29)"), or null when the marker is unreadable
     * or malformed. A null result must NEVER be treated as an update
     * (unknown = guard fires, the safe direction).
     */
    private fun parseMarkerVersionCode(previousInfo: String): Int? {
        return try {
            val match = Regex("version=.*\\((\\d+)\\)").find(previousInfo)
            match?.groupValues?.getOrNull(1)?.toIntOrNull()
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * v14.2.14 — text of the Download note for a stale marker that
     * was NOT a crash. Deliberately titled "app updated (NOT a
     * crash)" and written to a DIFFERENT file (UPDATE_NOTE_FILE) so
     * it can never be mistaken for the guard-fire crash marker.
     */
    private fun buildUpdateNoteText(
        previousInfo: String,
        glassState: String,
        phaseInfo: String,
        reason: String
    ): String {
        val now = Date()
        val isoLocal = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(now)
        val isoUtc = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(now)
        return StringBuilder()
            .appendLine("SmartDialer Pro — app updated (NOT a crash)")
            .appendLine("App: ${BuildConfig.APPLICATION_ID}")
            .appendLine("Version now: ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
            .appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            .appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            .appendLine("Time: $isoLocal / $isoUtc")
            .appendLine()
            .appendLine("The previous launch ended without a clean exit because")
            .appendLine(reason + ".")
            .appendLine("This is NOT a crash — the guard did NOT fire.")
            .appendLine("Liquid Glass was left exactly as it was; nothing was")
            .appendLine("forced OFF. No action is needed.")
            .appendLine()
            .appendLine("--- what the guard found on this launch ---")
            .appendLine("glass at guard time: $glassState")
            .appendLine("startup phases reached by the previous launch:")
            .appendLine(phaseInfo)
            .appendLine()
            .appendLine("--- previous launch marker ---")
            .append(previousInfo)
            .toString()
    }

    private fun buildMarkerText(previousInfo: String, glassState: String, phaseInfo: String): String {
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
            .appendLine("The previous launch ended without a clean exit (its startup")
            .appendLine("marker was never cleared) — most likely a NATIVE crash")
            .appendLine("(RenderThread / GPU driver) while the app was in the")
            .appendLine("foreground. See the phase log below for how far it got:")
            .appendLine("first-frame-drawn present means the first frame drew")
            .appendLine("fine and the crash came later, while glass was ON.")
            .appendLine("No Java crash log was written for it, so the crash is")
            .appendLine("almost certainly NATIVE (RenderThread / GPU driver).")
            .appendLine("Liquid Glass has been forced OFF for this launch so the")
            .appendLine("app can open. You can turn it back ON from Settings >")
            .appendLine("Liquid Glass; if it crashes again, the next launch will")
            .appendLine("force it OFF again.")
            .appendLine()
            .appendLine("--- what the guard found on this launch ---")
            .appendLine("glass at guard time: $glassState")
            .appendLine("startup phases reached by the previous launch:")
            .appendLine(phaseInfo)
            .appendLine()
            .appendLine("--- previous launch marker ---")
            .append(previousInfo)
            .toString()
    }
}
