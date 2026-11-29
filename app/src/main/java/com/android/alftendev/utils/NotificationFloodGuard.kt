package com.android.alftendev.utils

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/**
 * Per-package sliding-window rate limiter to prevent storage/CPU surges
 * when an app fires a burst of notifications in a short duration.
 */
object NotificationFloodGuard {
    private const val WINDOW_MS = 10_000L
    private const val COOLDOWN_MS = 30_000L
    private const val DEFAULT_MAX_PER_WINDOW = 8

    private val timestampsByPackage = ConcurrentHashMap<String, ArrayDeque<Long>>()
    private val cooldownUntilByPackage = ConcurrentHashMap<String, Long>()
    private val LOGGER = CustomLog("noti-flood-guard")

    fun shouldAllow(
        packageName: String,
        nowMs: Long = System.currentTimeMillis(),
        enabled: Boolean = MySharedPref.isFloodProtectionEnabled(),
        maxPerWindow: Int = MySharedPref.getFloodMaxPerWindow(),
        context: Context? = null
    ): Boolean {
        if (!enabled) {
            return true
        }

        val limit = maxPerWindow.coerceAtLeast(2)

        val cooldownUntil = cooldownUntilByPackage[packageName]
        if (cooldownUntil != null) {
            if (nowMs < cooldownUntil) {
                return false
            }
            cooldownUntilByPackage.remove(packageName)
        }

        val queue = timestampsByPackage.getOrPut(packageName) { ArrayDeque() }
        synchronized(queue) {
            while (queue.isNotEmpty() && nowMs - queue.first() > WINDOW_MS) {
                queue.removeFirst()
            }

            if (queue.size >= limit) {
                cooldownUntilByPackage[packageName] = nowMs + COOLDOWN_MS
                queue.clear()
                LOGGER.log("Flood protection triggered for $packageName (>$limit in ${WINDOW_MS / 1000}s); cooling down ${COOLDOWN_MS / 1000}s")
                context?.let {
                    AppEventLog.log(it, "FLOOD", "Ignored burst from $packageName (>$limit in ${WINDOW_MS / 1000}s)")
                }
                return false
            }

            queue.addLast(nowMs)
            return true
        }
    }

    fun reset() {
        timestampsByPackage.clear()
        cooldownUntilByPackage.clear()
    }
}
