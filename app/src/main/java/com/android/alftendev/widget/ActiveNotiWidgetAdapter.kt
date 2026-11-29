package com.android.alftendev.widget

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.android.alftendev.R
import com.android.alftendev.models.getParsedNoti
import com.android.alftendev.services.ActiveNotificationItem
import com.android.alftendev.services.NotificationListenerServiceImpl
import com.android.alftendev.utils.DateUtils.dateFormatter
import java.util.Date

class ActiveNotiWidgetAdapter(private val context: Context) :
    RemoteViewsService.RemoteViewsFactory {

    @Volatile
    private var items: List<ActiveNotificationItem> = emptyList()

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        items = NotificationListenerServiceImpl.getActiveNotificationsSnapshot()
    }

    override fun onDestroy() {
        items = emptyList()
    }

    override fun getCount(): Int = items.size

    override fun getViewAt(position: Int): RemoteViews {
        val item = items.getOrNull(position)
            ?: return RemoteViews(context.packageName, R.layout.active_widget_list_item)

        val views = RemoteViews(context.packageName, R.layout.active_widget_list_item)
        val parsed = getParsedNoti(
            title = item.title,
            text = item.text,
            packageName = item.packageName,
            context = context
        )

        views.setTextViewText(R.id.item_text, parsed.title)
        views.setTextViewText(R.id.item_description, parsed.text)
        views.setTextViewText(R.id.noti_date, dateFormatter(Date(item.postTime)))
        views.setImageViewIcon(R.id.item_image, parsed.icon)

        val dismissFillIn = Intent().apply {
            putExtra(ActiveNotiWidgetProvider.EXTRA_ACTION_TYPE, ActiveNotiWidgetProvider.ACTION_DISMISS_NOTIFICATION)
            putExtra(ActiveNotiWidgetProvider.EXTRA_NOTIFICATION_KEY, item.key)
        }
        views.setOnClickFillInIntent(R.id.btn_dismiss_noti, dismissFillIn)

        val openFillIn = Intent().apply {
            putExtra(ActiveNotiWidgetProvider.EXTRA_PACKAGE_NAME, item.packageName)
        }
        views.setOnClickFillInIntent(R.id.active_widget_item_root, openFillIn)

        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long =
        items.getOrNull(position)?.key?.hashCode()?.toLong() ?: position.toLong()

    override fun hasStableIds(): Boolean = true
}
