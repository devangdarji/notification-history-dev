package com.android.alftendev.utils

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight ring-buffer event & error log stored in internal filesDir
 * so users can inspect missed notifications, flood drops, service disconnects, and errors.
 */
object AppEventLog {
    private const val LOG_FILE_NAME = "app_events.log"
    private const val MAX_LINES = 200
    private val lock = Any()
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())

    fun log(context: Context, level: String, message: String) {
        synchronized(lock) {
            try {
                val file = File(context.filesDir, LOG_FILE_NAME)
                val timestamp = dateFormat.format(Date())
                val line = "[$timestamp] [$level] $message"

                val existing = if (file.exists()) {
                    file.readLines().takeLast(MAX_LINES - 1)
                } else {
                    emptyList()
                }

                val updated = existing + line
                file.writeText(updated.joinToString("\n") + "\n")
            } catch (_: Exception) {
            }
        }
    }

    fun readLogs(context: Context): String {
        synchronized(lock) {
            return try {
                val file = File(context.filesDir, LOG_FILE_NAME)
                if (!file.exists()) {
                    ""
                } else {
                    file.readLines().reversed().joinToString("\n")
                }
            } catch (_: Exception) {
                ""
            }
        }
    }

    fun clearLogs(context: Context) {
        synchronized(lock) {
            try {
                File(context.filesDir, LOG_FILE_NAME).delete()
            } catch (_: Exception) {
            }
        }
    }
}
