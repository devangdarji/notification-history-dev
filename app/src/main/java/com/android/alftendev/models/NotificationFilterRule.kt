package com.android.alftendev.models

import org.json.JSONObject
import java.util.UUID

enum class RuleField(val displayLabel: String) {
    TITLE("Title"),
    TEXT("Text"),
    SUB_TEXT("Sub-text"),
    CHANNEL_ID("Channel ID"),
    CATEGORY("Category"),
    ANY("Any field")
}

enum class RuleMatchType(val displayLabel: String) {
    CONTAINS("Contains"),
    EQUALS("Equals"),
    STARTS_WITH("Starts with"),
    REGEX("Regex")
}

enum class RuleAction(val displayLabel: String) {
    KEEP_FIRST_IGNORE_REPEAT("Allow 1st, ignore repeats"),
    ALWAYS_IGNORE("Always ignore")
}

data class NotificationFilterRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val packageName: String = "",
    val field: RuleField = RuleField.TEXT,
    val matchType: RuleMatchType = RuleMatchType.CONTAINS,
    val pattern: String,
    val action: RuleAction = RuleAction.KEEP_FIRST_IGNORE_REPEAT,
    val windowMinutes: Int = 15,
    val enabled: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("packageName", packageName)
        put("field", field.name)
        put("matchType", matchType.name)
        put("pattern", pattern)
        put("action", action.name)
        put("windowMinutes", windowMinutes)
        put("enabled", enabled)
    }

    companion object {
        fun fromJson(obj: JSONObject): NotificationFilterRule? {
            val pattern = obj.optString("pattern")
            if (pattern.isBlank()) return null

            val field = runCatching { RuleField.valueOf(obj.optString("field", RuleField.TEXT.name)) }
                .getOrDefault(RuleField.TEXT)
            val matchType = runCatching { RuleMatchType.valueOf(obj.optString("matchType", RuleMatchType.CONTAINS.name)) }
                .getOrDefault(RuleMatchType.CONTAINS)
            val action = runCatching { RuleAction.valueOf(obj.optString("action", RuleAction.KEEP_FIRST_IGNORE_REPEAT.name)) }
                .getOrDefault(RuleAction.KEEP_FIRST_IGNORE_REPEAT)

            return NotificationFilterRule(
                id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                name = obj.optString("name").ifBlank { pattern },
                packageName = obj.optString("packageName", ""),
                field = field,
                matchType = matchType,
                pattern = pattern,
                action = action,
                windowMinutes = obj.optInt("windowMinutes", 15).coerceAtLeast(1),
                enabled = obj.optBoolean("enabled", true)
            )
        }
    }
}
