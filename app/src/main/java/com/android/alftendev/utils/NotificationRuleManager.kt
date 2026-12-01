package com.android.alftendev.utils

import com.android.alftendev.models.NotificationFilterRule
import com.android.alftendev.models.RuleAction
import com.android.alftendev.models.RuleField
import com.android.alftendev.models.RuleMatchType
import org.json.JSONArray
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Evaluates user-defined notification filtering rules (allow-1st-ignore-repeats or always-ignore)
 * against title, text, subText, channelId, and category.
 */
object NotificationRuleManager {
    private val rulesCache = CopyOnWriteArrayList<NotificationFilterRule>()
    private val lastAllowedByRuleKey = ConcurrentHashMap<String, Long>()

    @Volatile
    private var initialized = false

    private fun ensureLoaded() {
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    reloadFromPrefs()
                    initialized = true
                }
            }
        }
    }

    fun reloadFromPrefs() {
        val raw = MySharedPref.getFilterRulesJson()
        val parsed = mutableListOf<NotificationFilterRule>()
        if (raw.isNotBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    NotificationFilterRule.fromJson(obj)?.let { parsed.add(it) }
                }
            } catch (_: Exception) {
            }
        }
        rulesCache.clear()
        rulesCache.addAll(parsed)
    }

    fun getRules(): List<NotificationFilterRule> {
        ensureLoaded()
        return rulesCache.toList()
    }

    fun saveRules(rules: List<NotificationFilterRule>) {
        val arr = JSONArray()
        rules.forEach { arr.put(it.toJson()) }
        MySharedPref.setFilterRulesJson(arr.toString())
        rulesCache.clear()
        rulesCache.addAll(rules)
        lastAllowedByRuleKey.clear()
    }

    fun addOrUpdateRule(rule: NotificationFilterRule) {
        ensureLoaded()
        val updated = rulesCache.toMutableList()
        val idx = updated.indexOfFirst { it.id == rule.id }
        if (idx >= 0) {
            updated[idx] = rule
        } else {
            updated.add(0, rule)
        }
        saveRules(updated)
    }

    fun deleteRule(ruleId: String) {
        ensureLoaded()
        saveRules(rulesCache.filterNot { it.id == ruleId })
    }

    fun toggleRule(ruleId: String, enabled: Boolean) {
        ensureLoaded()
        val updated = rulesCache.map {
            if (it.id == ruleId) it.copy(enabled = enabled) else it
        }
        saveRules(updated)
    }

    fun shouldDropNotification(
        packageName: String,
        title: String,
        text: String,
        subText: String?,
        category: String?,
        channelId: String?,
        isRemoval: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        ensureLoaded()
        if (rulesCache.isEmpty()) return false

        for (rule in rulesCache) {
            if (!rule.enabled) continue
            if (!matchesRule(rule, packageName, title, text, subText, category, channelId)) continue

            when (rule.action) {
                RuleAction.ALWAYS_IGNORE -> return true
                RuleAction.KEEP_FIRST_IGNORE_REPEAT -> {
                    val key = "${rule.id}|$packageName"
                    val windowMs = rule.windowMinutes.coerceAtLeast(1) * 60_000L
                    val lastAllowed = lastAllowedByRuleKey[key]

                    if (isRemoval) {
                        if (lastAllowed != null && (nowMs - lastAllowed) < windowMs) {
                            return true
                        }
                    } else {
                        if (lastAllowed == null || (nowMs - lastAllowed) >= windowMs) {
                            lastAllowedByRuleKey[key] = nowMs
                            return false
                        } else {
                            return true
                        }
                    }
                }
            }
        }
        return false
    }

    fun shouldHideInWidget(
        packageName: String,
        title: String,
        text: String,
        subText: String?,
        category: String?,
        channelId: String?
    ): Boolean {
        ensureLoaded()
        for (rule in rulesCache) {
            if (!rule.enabled) continue
            if (rule.action == RuleAction.ALWAYS_IGNORE &&
                matchesRule(rule, packageName, title, text, subText, category, channelId)
            ) {
                return true
            }
        }
        return false
    }

    private fun matchesRule(
        rule: NotificationFilterRule,
        packageName: String,
        title: String,
        text: String,
        subText: String?,
        category: String?,
        channelId: String?
    ): Boolean {
        if (rule.packageName.isNotBlank() && !rule.packageName.equals(packageName, ignoreCase = true)) {
            return false
        }

        val candidates = when (rule.field) {
            RuleField.TITLE -> listOf(title)
            RuleField.TEXT -> listOf(text)
            RuleField.SUB_TEXT -> listOf(subText.orEmpty())
            RuleField.CHANNEL_ID -> listOf(channelId.orEmpty())
            RuleField.CATEGORY -> listOf(category.orEmpty())
            RuleField.ANY -> listOf(title, text, subText.orEmpty(), channelId.orEmpty(), category.orEmpty())
        }

        return candidates.any { value ->
            if (value.isBlank()) return@any false
            when (rule.matchType) {
                RuleMatchType.CONTAINS -> value.contains(rule.pattern, ignoreCase = true)
                RuleMatchType.EQUALS -> value.equals(rule.pattern, ignoreCase = true)
                RuleMatchType.STARTS_WITH -> value.startsWith(rule.pattern, ignoreCase = true)
                RuleMatchType.REGEX -> runCatching {
                    Regex(rule.pattern, RegexOption.IGNORE_CASE).containsMatchIn(value)
                }.getOrDefault(false)
            }
        }
    }

    fun getSuggestedPresets(): List<NotificationFilterRule> = listOf(
        NotificationFilterRule(
            id = "preset_play_store_downloading",
            name = "Play Store: Download Progress",
            packageName = "com.android.vending",
            field = RuleField.SUB_TEXT,
            matchType = RuleMatchType.CONTAINS,
            pattern = "Downloading",
            action = RuleAction.KEEP_FIRST_IGNORE_REPEAT,
            windowMinutes = 10
        ),
        NotificationFilterRule(
            id = "preset_maps_navigation",
            name = "Google Maps: Navigation Updates",
            packageName = "com.google.android.apps.maps",
            field = RuleField.CATEGORY,
            matchType = RuleMatchType.EQUALS,
            pattern = "navigation",
            action = RuleAction.KEEP_FIRST_IGNORE_REPEAT,
            windowMinutes = 30
        ),
        NotificationFilterRule(
            id = "preset_cx_operations",
            name = "Cx File Explorer: Running Operations",
            packageName = "com.cxinventor.file.explorer",
            field = RuleField.CHANNEL_ID,
            matchType = RuleMatchType.EQUALS,
            pattern = "important_operation",
            action = RuleAction.KEEP_FIRST_IGNORE_REPEAT,
            windowMinutes = 5
        ),
        NotificationFilterRule(
            id = "preset_messages_background",
            name = "Messages: Background Work",
            packageName = "com.google.android.apps.messaging",
            field = RuleField.TEXT,
            matchType = RuleMatchType.CONTAINS,
            pattern = "doing work in the background",
            action = RuleAction.ALWAYS_IGNORE,
            windowMinutes = 60
        ),
        NotificationFilterRule(
            id = "preset_opera_return",
            name = "Opera: Waiting for Return",
            packageName = "com.opera.browser",
            field = RuleField.TEXT,
            matchType = RuleMatchType.CONTAINS,
            pattern = "waiting for you to return",
            action = RuleAction.ALWAYS_IGNORE,
            windowMinutes = 60
        ),
        NotificationFilterRule(
            id = "preset_media_transport",
            name = "Media Player Controls (All Apps)",
            packageName = "",
            field = RuleField.CATEGORY,
            matchType = RuleMatchType.EQUALS,
            pattern = "transport",
            action = RuleAction.ALWAYS_IGNORE,
            windowMinutes = 60
        ),
        NotificationFilterRule(
            id = "preset_service_updates",
            name = "Background Service Alerts (All Apps)",
            packageName = "",
            field = RuleField.CATEGORY,
            matchType = RuleMatchType.EQUALS,
            pattern = "service",
            action = RuleAction.KEEP_FIRST_IGNORE_REPEAT,
            windowMinutes = 30
        )
    )
}
