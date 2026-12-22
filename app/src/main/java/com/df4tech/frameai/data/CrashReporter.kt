package com.df4tech.frameai.data

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

object CrashReporter {
    private fun file(ctx: Context) = File(ctx.filesDir, "last_crash.txt")
    fun install(ctx: Context) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            try {
                val sw = StringWriter(); e.printStackTrace(PrintWriter(sw))
                // Real installed version, never a hardcoded literal that goes stale.
                val version = try {
                    @Suppress("DEPRECATION")
                    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
                } catch (_: Throwable) { "?" }
                file(ctx).writeText("FRAME AI $version Android ${Build.VERSION.RELEASE} (${Build.MODEL})\n$sw")
            } catch (_: Throwable) {}
            prev?.uncaughtException(thread, e)
        }
    }
    fun lastCrash(ctx: Context): String? = try {
        file(ctx).takeIf { it.exists() && it.length() > 0 }?.readText()?.take(4000)
    } catch (_: Throwable) { null }
    fun clear(ctx: Context) { try { file(ctx).delete() } catch (_: Throwable) {} }
}
