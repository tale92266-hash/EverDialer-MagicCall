/*
 * Ever Dialer - SmartDialer Pro.
 *
 * Copyright (C) 2026 Hari Prabhu and Ever Dialer contributors
 * (https://github.com/hari161008/Ever-Dialer)
 *
 * v14.2.7 — Crash reporter (Sam's order, 2026-11-30): v14.2.5 and
 * v14.2.6 both crash on open and there is no stack trace, so every
 * uncaught Java/Kotlin exception is now written to the Download
 * folder BEFORE the process dies. Installed from CrashInitProvider,
 * which Android creates before Application.onCreate, so even a
 * startup crash is captured.
 *
 * Design rules (deliberate, do not "improve" casually):
 * - NO Koin, NO prefs, NO network, NO heavy init inside the handler.
 *   Only BuildConfig constants, android.os.Build fields and date
 *   formatting — the handler runs on a dying thread and must not
 *   throw itself.
 * - Write is SYNCHRONOUS (write + flush + sync/close) before the
 *   previous (system) handler is chained, otherwise the process is
 *   killed before the log lands on disk.
 * - Download folder via MediaStore (API 29+, no runtime permission
 *   needed). Fallbacks, in order: public Downloads dir (API < 29,
 *   WRITE_EXTERNAL_STORAGE is declared maxSdkVersion 29),
 *   app-specific external files dir, internal files dir.
 * - After writing, the PREVIOUS default handler is always chained so
 *   Android's normal "App keeps stopping" behaviour and process
 *   death still happen. If there was no previous handler, the
 *   process is killed explicitly.
 * - LIMITATION (honest): this catches Java/Kotlin uncaught
 *   exceptions only. A NATIVE crash (e.g. a RenderThread SIGSEGV in
 *   the GPU driver) never reaches this handler — if a crash happens
 *   and NO log file appears in Download, that itself tells us the
 *   crash is native, and the next step is a logcat/tombstone.
 */

package com.coolappstore.everdialer.by.svhp.crash

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.MediaStore
import com.coolappstore.everdialer.by.svhp.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

object CrashReporter {

    private val installed = AtomicBoolean(false)
    private val handling = AtomicBoolean(false)

    /** File-name prefix, also used by the static dex check. */
    const val LOG_FILE_PREFIX = "SmartDialer-crash-"

    fun isInstalled(): Boolean = installed.get()

    fun install(context: Context) {
        if (!installed.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            // Re-entrancy guard: if we crash while handling a crash,
            // hand straight over to the system handler.
            if (!handling.compareAndSet(false, true)) {
                previous?.uncaughtException(thread, throwable)
                return@setDefaultUncaughtExceptionHandler
            }
            try {
                writeCrashLog(appContext, thread, throwable)
            } catch (_: Throwable) {
                // Never let the reporter itself kill the chaining.
            } finally {
                try {
                    if (previous != null) {
                        previous.uncaughtException(thread, throwable)
                    } else {
                        Process.killProcess(Process.myPid())
                        exitProcess(10)
                    }
                } catch (_: Throwable) {
                    try {
                        Process.killProcess(Process.myPid())
                    } catch (_: Throwable) {
                    }
                    exitProcess(10)
                }
            }
        }
    }

    private fun buildReport(thread: Thread, throwable: Throwable): Pair<String, ByteArray> {
        val now = Date()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(now)
        val isoLocal = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(now)
        val isoUtc = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(now)
        val safeVersion = BuildConfig.VERSION_NAME.replace(Regex("[^A-Za-z0-9._-]"), "-")
        val fileName = "$LOG_FILE_PREFIX$safeVersion-$stamp.txt"

        val traceWriter = StringWriter()
        throwable.printStackTrace(PrintWriter(traceWriter))

        val report = StringBuilder()
            .appendLine("SmartDialer Pro — crash log")
            .appendLine("App: ${BuildConfig.APPLICATION_ID}")
            .appendLine("Version: ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
            .appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            .appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            .appendLine("Time: $isoLocal / $isoUtc")
            .appendLine("Thread: ${thread.name} (id ${thread.id})")
            .appendLine("--- stack trace (incl. cause chain) ---")
            .append(traceWriter.toString())
            .toString()
        return fileName to report.toByteArray(Charsets.UTF_8)
    }

    /**
     * Tries each destination in order; returns true on the first
     * successful write. A failed destination never blocks the next.
     */
    fun writeCrashLog(context: Context, thread: Thread, throwable: Throwable): Boolean {
        val (fileName, bytes) = try {
            buildReport(thread, throwable)
        } catch (_: Throwable) {
            return false
        }
        if (writeToMediaStoreDownloads(context, fileName, bytes)) return true
        if (writeToPublicDownloads(fileName, bytes)) return true
        if (writeToFile(File(context.getExternalFilesDir(null), "crash-logs/$fileName"), bytes)) return true
        if (writeToFile(File(context.filesDir, "crash-logs/$fileName"), bytes)) return true
        return false
    }

    /**
     * v14.2.8 — Write an arbitrary plain-text file to the Download folder
     * (used by StartupGuard's native-crash marker). Same destination
     * order as the crash log: MediaStore Downloads, public Downloads
     * (API < 29), app external files, internal files.
     */
    fun writeTextFileToDownloads(context: Context, fileName: String, text: String): Boolean {
        val bytes = try {
            text.toByteArray(Charsets.UTF_8)
        } catch (_: Throwable) {
            return false
        }
        if (writeToMediaStoreDownloads(context, fileName, bytes)) return true
        if (writeToPublicDownloads(fileName, bytes)) return true
        if (writeToFile(File(context.getExternalFilesDir(null), "crash-logs/$fileName"), bytes)) return true
        if (writeToFile(File(context.filesDir, "crash-logs/$fileName"), bytes)) return true
        return false
    }

    /** API 29+: MediaStore Downloads collection, no permission needed. */
    private fun writeToMediaStoreDownloads(context: Context, fileName: String, bytes: ByteArray): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri: Uri = context.contentResolver.insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, values
            ) ?: return false
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: return false
            true
        } catch (_: Throwable) {
            false
        }
    }

    /** API < 29: public Downloads dir (WRITE_EXTERNAL_STORAGE is declared, maxSdkVersion 29). */
    private fun writeToPublicDownloads(fileName: String, bytes: ByteArray): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return false
        return try {
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            writeToFile(File(dir, fileName), bytes)
        } catch (_: Throwable) {
            false
        }
    }

    /** Synchronous file write with fsync so the bytes survive the dying process. */
    private fun writeToFile(file: File, bytes: ByteArray): Boolean {
        return try {
            file.parentFile?.mkdirs()
            FileOutputStream(file).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            true
        } catch (_: Throwable) {
            false
        }
    }
}
