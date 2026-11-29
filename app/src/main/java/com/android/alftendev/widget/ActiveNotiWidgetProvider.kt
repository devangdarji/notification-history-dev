package com.android.alftendev.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import com.android.alftendev.R
import com.android.alftendev.services.NotificationListenerServiceImpl

class ActiveNotiWidgetProvider : AppWidgetProvider() {
    companion object {
        const val ACTION_ITEM_CLICK = "com.android.alftendev.widget.ACTION_ACTIVE_ITEM_CLICK"
        const val ACTION_CLEAR_ALL = "com.android.alftendev.widget.ACTION_CLEAR_ALL_ACTIVE"
        const val ACTION_REFRESH = "com.android.alftendev.widget.ACTION_REFRESH_ACTIVE"
        const val EXTRA_NOTIFICATION_KEY = "extra_notification_key"

        private const val DOUBLE_TAP_PREFS = "ActiveWidgetClickPrefs"
        private const val KEY_LAST_CLICK_KEY = "last_click_key"
        private const val KEY_LAST_CLICK_TIME = "last_click_time"
        private const val DOUBLE_TAP_WINDOW_MS = 700L
        private const val REFRESH_DEBOUNCE_MS = 400L

        private val mainHandler = Handler(Looper.getMainLooper())
        private var pendingRefreshRunnable: Runnable? = null

        fun refreshAllWidgets(context: Context) {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx)
            val componentName = ComponentName(appCtx, ActiveNotiWidgetProvider::class.java)
            if (manager.getAppWidgetIds(componentName).isEmpty()) {
                return
            }

            mainHandler.post {
                pendingRefreshRunnable?.let { mainHandler.removeCallbacks(it) }
                val runnable = Runnable {
                    val ids = manager.getAppWidgetIds(componentName)
                    if (ids.isNotEmpty()) {
                        val hasItems =
                            NotificationListenerServiceImpl.getActiveNotificationsSnapshot().isNotEmpty()
                        for (id in ids) {
                            val views = RemoteViews(appCtx.packageName, R.layout.active_widget_layout)
                            views.setViewVisibility(
                                R.id.activeWidgetHeader,
                                if (hasItems) View.VISIBLE else View.GONE
                            )
                            manager.partiallyUpdateAppWidget(id, views)
                        }
                        manager.notifyAppWidgetViewDataChanged(ids, R.id.active_widget_list)
                    }
                }
                pendingRefreshRunnable = runnable
                mainHandler.postDelayed(runnable, REFRESH_DEBOUNCE_MS)
            }
        }

        private fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.active_widget_layout)
            val hasItems = NotificationListenerServiceImpl.getActiveNotificationsSnapshot().isNotEmpty()
            views.setViewVisibility(
                R.id.activeWidgetHeader,
                if (hasItems) View.VISIBLE else View.GONE
            )

            val serviceIntent = Intent(context, ActiveNotiWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.active_widget_list, serviceIntent)
            views.setEmptyView(R.id.active_widget_list, R.id.active_widget_empty)

            // Template PendingIntent for double-tap-to-dismiss on list items
            val itemTemplateIntent = Intent(context, ActiveNotiWidgetProvider::class.java).apply {
                action = ACTION_ITEM_CLICK
            }
            val templateFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val itemPendingIntent = PendingIntent.getBroadcast(
                context,
                appWidgetId,
                itemTemplateIntent,
                templateFlags
            )
            views.setPendingIntentTemplate(R.id.active_widget_list, itemPendingIntent)

            // Refresh button
            val refreshIntent = Intent(context, ActiveNotiWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
            }
            val immutableFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            views.setOnClickPendingIntent(
                R.id.btnActiveWidgetRefresh,
                PendingIntent.getBroadcast(context, 1001, refreshIntent, immutableFlags)
            )

            // Clear all button
            val clearAllIntent = Intent(context, ActiveNotiWidgetProvider::class.java).apply {
                action = ACTION_CLEAR_ALL
            }
            views.setOnClickPendingIntent(
                R.id.btnActiveWidgetClearAll,
                PendingIntent.getBroadcast(context, 1002, clearAllIntent, immutableFlags)
            )

            appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.active_widget_list)
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_ITEM_CLICK -> {
                val key = intent.getStringExtra(EXTRA_NOTIFICATION_KEY)
                if (!key.isNullOrBlank()) {
                    val prefs = context.getSharedPreferences(DOUBLE_TAP_PREFS, Context.MODE_PRIVATE)
                    val lastKey = prefs.getString(KEY_LAST_CLICK_KEY, null)
                    val lastTime = prefs.getLong(KEY_LAST_CLICK_TIME, 0L)
                    val now = System.currentTimeMillis()

                    if (key == lastKey && (now - lastTime) <= DOUBLE_TAP_WINDOW_MS) {
                        prefs.edit().remove(KEY_LAST_CLICK_KEY).remove(KEY_LAST_CLICK_TIME).apply()
                        NotificationListenerServiceImpl.dismissActiveNotification(key)
                        refreshAllWidgets(context)
                    } else {
                        prefs.edit()
                            .putString(KEY_LAST_CLICK_KEY, key)
                            .putLong(KEY_LAST_CLICK_TIME, now)
                            .apply()
                    }
                }
            }

            ACTION_CLEAR_ALL -> {
                NotificationListenerServiceImpl.clearAllActiveNotifications()
                refreshAllWidgets(context)
            }

            ACTION_REFRESH -> {
                refreshAllWidgets(context)
            }
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context?,
        appWidgetManager: AppWidgetManager?,
        appWidgetId: Int,
        newOptions: Bundle?
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        if (context != null && appWidgetManager != null) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }
}
