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
import android.widget.RemoteViews
import com.android.alftendev.R
import com.android.alftendev.activities.MainActivity
import com.android.alftendev.services.NotificationListenerServiceImpl
import com.android.alftendev.utils.Utils

class ActiveNotiWidgetProvider : AppWidgetProvider() {
    companion object {
        const val ACTION_ITEM_CLICK = "com.android.alftendev.widget.ACTION_ACTIVE_ITEM_CLICK"
        const val ACTION_DISMISS_NOTIFICATION = "com.android.alftendev.widget.ACTION_DISMISS_NOTIFICATION"
        const val ACTION_CLEAR_ALL = "com.android.alftendev.widget.ACTION_CLEAR_ALL_ACTIVE"
        const val ACTION_REFRESH = "com.android.alftendev.widget.ACTION_REFRESH_ACTIVE"
        const val EXTRA_NOTIFICATION_KEY = "extra_notification_key"
        const val EXTRA_PACKAGE_NAME = "extra_package_name"
        const val EXTRA_ACTION_TYPE = "extra_action_type"

        fun refreshAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val componentName = ComponentName(context, ActiveNotiWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(componentName)
            if (ids.isNotEmpty()) {
                manager.notifyAppWidgetViewDataChanged(ids, R.id.active_widget_list)
            }
        }

        private fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.active_widget_layout)

            val serviceIntent = Intent(context, ActiveNotiWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.active_widget_list, serviceIntent)
            views.setEmptyView(R.id.active_widget_list, R.id.active_widget_empty)

            // Template PendingIntent for list item clicks & dismiss button clicks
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
                val subAction = intent.getStringExtra(EXTRA_ACTION_TYPE)
                if (subAction == ACTION_DISMISS_NOTIFICATION) {
                    val key = intent.getStringExtra(EXTRA_NOTIFICATION_KEY)
                    if (!key.isNullOrBlank()) {
                        NotificationListenerServiceImpl.dismissActiveNotification(key)
                        refreshAllWidgets(context)
                    }
                } else {
                    val pkg = intent.getStringExtra(EXTRA_PACKAGE_NAME)
                    if (!pkg.isNullOrBlank()) {
                        Utils.openApp(pkg, context)
                    } else {
                        val launchIntent = Intent(context, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        context.startActivity(launchIntent)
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
