package com.android.alftendev.widget

import android.content.Intent
import android.widget.RemoteViewsService

class ActiveNotiWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return ActiveNotiWidgetAdapter(this.applicationContext)
    }
}
