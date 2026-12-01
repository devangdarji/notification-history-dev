package com.android.alftendev.utils

import android.content.Context
import androidx.core.content.edit
import com.android.alftendev.MyApplication
import com.android.alftendev.models.PackageName
import com.android.alftendev.models.PackageName_
import com.android.alftendev.utils.computables.PackageSettingsCache
import org.json.JSONArray
import org.json.JSONObject

/**
 * Text-based JSON export/import of app preferences and per-app rules (blacklist/whitelist/chat).
 */
object SettingsImportExportUtils {

    fun exportSettingsToJson(context: Context): String {
        val prefs = context.getSharedPreferences(MyApplication.sharedPrefName, Context.MODE_PRIVATE)
        val prefsJson = JSONObject()

        prefs.all.forEach { (key, value) ->
            when (value) {
                is Boolean, is Int, is Long, is Float, is String -> prefsJson.put(key, value)
            }
        }

        val packagesArray = JSONArray()
        MyApplication.packageNames.all.forEach { pkg ->
            if (pkg.isBlackList || pkg.isWhiteList || pkg.isChat) {
                packagesArray.put(JSONObject().apply {
                    put("pkg", pkg.pkg)
                    put("name", pkg.name ?: "")
                    put("isBlackList", pkg.isBlackList)
                    put("isWhiteList", pkg.isWhiteList)
                    put("isChat", pkg.isChat)
                })
            }
        }

        val root = JSONObject().apply {
            put("version", 1)
            put("prefs", prefsJson)
            put("packages", packagesArray)
        }
        return root.toString(2)
    }

    fun importSettingsFromJson(context: Context, rawJson: String): Result<Int> {
        return try {
            val root = JSONObject(rawJson.trim())
            val prefsJson = root.optJSONObject("prefs")
            val prefs = context.getSharedPreferences(MyApplication.sharedPrefName, Context.MODE_PRIVATE)

            var importedCount = 0
            if (prefsJson != null) {
                prefs.edit(commit = true) {
                    val keys = prefsJson.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        when (val value = prefsJson.get(key)) {
                            is Boolean -> putBoolean(key, value)
                            is Int -> putInt(key, value)
                            is Long -> putInt(key, value.toInt())
                            is String -> putString(key, value)
                        }
                        importedCount++
                    }
                }
            }

            val packagesArray = root.optJSONArray("packages")
            if (packagesArray != null) {
                for (i in 0 until packagesArray.length()) {
                    val obj = packagesArray.optJSONObject(i) ?: continue
                    val pkgName = obj.optString("pkg")
                    if (pkgName.isBlank()) continue

                    val existing = MyApplication.packageNames
                        .query()
                        .equal(PackageName_.pkg, pkgName, io.objectbox.query.QueryBuilder.StringOrder.CASE_SENSITIVE)
                        .build()
                        .findFirst()

                    val entity = existing ?: PackageName(
                        pkg = pkgName,
                        name = obj.optString("name").ifBlank { null }
                    )
                    entity.isBlackList = obj.optBoolean("isBlackList", false)
                    entity.isWhiteList = obj.optBoolean("isWhiteList", false)
                    entity.isChat = obj.optBoolean("isChat", false)
                    MyApplication.packageNames.put(entity)
                    importedCount++
                }
                PackageSettingsCache.initCache()
            }

            NotificationRuleManager.reloadFromPrefs()

            Result.success(importedCount)
        } catch (e: Exception) {
            AppEventLog.log(context, "ERROR", "Settings import failed: ${e.message}")
            Result.failure(e)
        }
    }
}
