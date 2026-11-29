package com.android.alftendev.utils

import android.content.Context
import com.android.alftendev.MyApplication
import com.android.alftendev.models.Notifications_
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Tracks total app storage (ObjectBox DB + captured notification images)
 * and trims oldest notifications when the configured max storage limit is exceeded.
 */
object StorageLimitUtils {
    private const val CHECK_EVERY_N_NOTIFICATIONS = 25
    private val insertCounter = AtomicInteger(0)

    fun getUsedStorageBytes(context: Context): Long {
        return getDirSize(context.filesDir)
    }

    fun formatStorageMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.2f MB", mb)
    }

    fun enforceIfNeededThrottled(context: Context) {
        if (MySharedPref.getMaxStorageLimitMb() <= 0) return
        if (insertCounter.incrementAndGet() % CHECK_EVERY_N_NOTIFICATIONS == 0) {
            enforceStorageLimit(context)
        }
    }

    fun enforceStorageLimit(context: Context): Int {
        val limitMb = MySharedPref.getMaxStorageLimitMb()
        if (limitMb <= 0) return 0

        val limitBytes = limitMb.toLong() * 1024L * 1024L
        val targetBytes = (limitBytes * 0.90).toLong()
        var currentBytes = getUsedStorageBytes(context)
        if (currentBytes <= limitBytes) return 0

        var totalDeleted = 0
        try {
            while (currentBytes > targetBytes) {
                val oldestBatch = MyApplication.notifications
                    .query()
                    .order(Notifications_.time)
                    .build()
                    .find(0, 100)

                if (oldestBatch.isEmpty()) break

                val ids = oldestBatch.map { it.entityId }
                DBUtils.deleteMultipleNotificationByIds(ids)
                totalDeleted += ids.size
                currentBytes = getUsedStorageBytes(context)
            }

            if (totalDeleted > 0) {
                AppEventLog.log(
                    context,
                    "STORAGE",
                    "Deleted $totalDeleted oldest notifications to stay under ${limitMb} MB limit"
                )
            }
        } catch (e: Exception) {
            AppEventLog.log(context, "ERROR", "Storage cleanup failed: ${e.message}")
        }
        return totalDeleted
    }

    private fun getDirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        var sum = 0L
        dir.listFiles()?.forEach { child ->
            sum += if (child.isDirectory) getDirSize(child) else child.length()
        }
        return sum
    }
}
