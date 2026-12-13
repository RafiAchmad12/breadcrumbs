package com.trekkova.tk01.platform.debug

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local-only diagnostic telemetry logger for development & field QA.
 * Writes structured lines to `logcat` (`TK01_*`) and rotates an app-private rolling file
 * (`files/tk01_telemetry.log`, max 512 KB) without touching network or external storage.
 */
class Tk01TelemetryLog(context: Context) {
    private val logFile = File(context.applicationContext.filesDir, LOG_FILE_NAME)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeChannel = Channel<String>(capacity = 256)
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    init {
        scope.launch {
            for (line in writeChannel) {
                runCatching {
                    if (logFile.exists() && logFile.length() > MAX_LOG_BYTES) {
                        val backup = File(logFile.parentFile, "$LOG_FILE_NAME.prev")
                        if (backup.exists()) backup.delete()
                        logFile.renameTo(backup)
                    }
                    logFile.appendText(line + "\n")
                }
            }
        }
    }

    fun gnss(msg: String) = emit("TK01_GNSS", msg)

    fun nav(msg: String) = emit("TK01_NAV", msg)

    fun sensor(msg: String) = emit("TK01_SENSOR", msg)

    fun haptic(msg: String) = emit("TK01_HAPTIC", msg)

    fun ui(msg: String) = emit("TK01_UI", msg)

    private fun emit(tag: String, msg: String) {
        Log.d(tag, msg)
        val ts = synchronized(timeFormat) { timeFormat.format(Date()) }
        writeChannel.trySend("$ts [$tag] $msg")
    }

    companion object {
        private const val LOG_FILE_NAME = "tk01_telemetry.log"
        private const val MAX_LOG_BYTES = 512L * 1024L
    }
}
