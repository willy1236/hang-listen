package dev.willy1236.hanglisten

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 把閃退原因留下來，讓碰不到手機的人也能拿到。
 *
 * Java 例外由 [install] 掛上的 handler 寫下完整 stack trace；native 閃退和 ANR 抓不到例外，
 * 改從系統的 [ApplicationExitInfo]（Android 11 起）補上。
 */
internal object CrashLog {

    private const val MAX_TRACE_CHARS = 30_000

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }
                file(app).writeAtomically {
                    it.write(report(app, "Java 例外（執行緒 ${thread.name}）", trace.toString()).toByteArray())
                }
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** 上次閃退的報告；沒有閃退過或已經 [clear] 過就回傳 null。 */
    fun pending(context: Context): String? {
        val file = file(context)
        if (file.exists()) return file.readText()
        return lastSystemExit(context)
    }

    fun clear(context: Context) {
        file(context).delete()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            exits(context).firstOrNull()?.let { seen(context).writeText(it.timestamp.toString()) }
        }
    }

    private fun lastSystemExit(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val seenAt = seen(context).takeIf { it.exists() }?.readText()?.toLongOrNull() ?: 0L
        val exit = exits(context).firstOrNull { it.timestamp > seenAt } ?: return null
        val kind = when (exit.reason) {
            ApplicationExitInfo.REASON_CRASH -> "Java 例外"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native 閃退（signal ${exit.status}）"
            ApplicationExitInfo.REASON_ANR -> "ANR（沒有回應）"
            else -> return null
        }
        // ANR 的 trace 是文字；native 的是 protobuf，看不懂就不附
        val trace = if (exit.reason == ApplicationExitInfo.REASON_ANR) {
            runCatching { exit.traceInputStream?.bufferedReader()?.use { it.readText() } }.getOrNull()
        } else null
        return report(
            context,
            kind,
            listOfNotNull(exit.description, trace).joinToString("\n\n").ifEmpty { "系統沒有提供細節" },
            exit.timestamp,
        )
    }

    private fun exits(context: Context): List<ApplicationExitInfo> =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) emptyList()
        else context.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(context.packageName, 0, 16)
            .filter {
                it.reason == ApplicationExitInfo.REASON_CRASH ||
                    it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE ||
                    it.reason == ApplicationExitInfo.REASON_ANR
            }

    private fun report(context: Context, kind: String, detail: String, at: Long = System.currentTimeMillis()): String {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(at))
        return buildString {
            appendLine("掛聽 $version 閃退紀錄")
            appendLine("時間：$time")
            appendLine("裝置：${Build.MANUFACTURER} ${Build.MODEL}，Android ${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}）")
            appendLine("類型：$kind")
            appendLine()
            append(detail.take(MAX_TRACE_CHARS))
        }
    }

    private fun file(context: Context) = File(context.filesDir, "crash.txt")
    private fun seen(context: Context) = File(context.filesDir, "crash-seen.txt")
}
