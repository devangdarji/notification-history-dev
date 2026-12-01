package com.android.alftendev.services

import android.app.Notification
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.collection.LruCache
import com.android.alftendev.MyApplication
import com.android.alftendev.services.utils.NotiUtils.isAutoBlacklistedNotification
import com.android.alftendev.services.utils.NotiUtils.shouldDropByDefaultBlacklist
import com.android.alftendev.services.utils.NotiUtils.shouldDropByPackage
import com.android.alftendev.utils.AppEventLog
import com.android.alftendev.utils.CustomLog
import com.android.alftendev.utils.DBUtils.createNotification
import com.android.alftendev.utils.DBUtils.createNotificationDeleted
import com.android.alftendev.utils.DBUtils.createPackageName
import com.android.alftendev.utils.DBUtils.searchDeletedNot
import com.android.alftendev.utils.DBUtils.searchOneNot
import com.android.alftendev.utils.MySharedPref
import com.android.alftendev.utils.NotificationFloodGuard
import com.android.alftendev.utils.NotificationImageUtils
import com.android.alftendev.utils.NotificationRuleManager
import com.android.alftendev.utils.NotificationsUtils.sendNotification
import com.android.alftendev.utils.StorageLimitUtils
import com.android.alftendev.utils.computables.PackageSettingsCache.packageNameExists
import com.android.alftendev.widget.ActiveNotiWidgetProvider
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

data class ActiveNotificationItem(
    val key: String,
    val packageName: String,
    val title: String,
    val text: String,
    val postTime: Long
)

class NotificationListenerServiceImpl : NotificationListenerService() {
    private data class LastNotiData(val title: String, val text: String, val date: Long)

    private data class NotificationData(
        val title: String,
        val text: String,
        val bigText: String,
        val conversationTitle: String,
        val infoText: String,
        val peopleList: String,
        val titleBig: String
    )

    private val notiExecutor = Executors.newSingleThreadExecutor()
    private val recentNotificationsCache = LruCache<String, LastNotiData>(30)

    companion object {
        val LOGGER = CustomLog("not-listener")
        private const val DUPLICATE_NOTIFICATION_TIME_WINDOW_MS = 30 * 1000L

        @Volatile
        private var serviceRef: WeakReference<NotificationListenerServiceImpl>? = null

        private val suppressedWidgetKeys = ConcurrentHashMap.newKeySet<String>()

        fun getActiveNotificationsSnapshot(): List<ActiveNotificationItem> {
            val service = serviceRef?.get() ?: return emptyList()
            return try {
                service.activeNotifications
                    ?.filter {
                        it.packageName != service.packageName &&
                            (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 &&
                            !suppressedWidgetKeys.contains(it.key)
                    }
                    ?.mapNotNull { sbn ->
                        val extras = sbn.notification?.extras ?: return@mapNotNull null
                        val title = extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()
                            ?.takeIf { it.isNotBlank() }
                            ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
                        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                            ?.mapNotNull { it?.toString()?.takeIf { line -> line.isNotBlank() } }
                            ?.joinToString("\n")
                            .orEmpty()
                        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                        val fullText = when {
                            bigText.isNotBlank() -> bigText
                            textLines.isNotBlank() -> textLines
                            else -> text
                        }
                        if (title.isEmpty() && fullText.isEmpty()) return@mapNotNull null

                        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
                        val category = sbn.notification.category
                        val channelId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            sbn.notification.channelId
                        } else null

                        if (NotificationRuleManager.shouldHideInWidget(
                                packageName = sbn.packageName,
                                title = title,
                                text = fullText,
                                subText = subText,
                                category = category,
                                channelId = channelId
                            )
                        ) {
                            return@mapNotNull null
                        }

                        ActiveNotificationItem(
                            key = sbn.key,
                            packageName = sbn.packageName,
                            title = title,
                            text = fullText,
                            postTime = sbn.postTime
                        )
                    }
                    ?.sortedByDescending { it.postTime }
                    ?: emptyList()
            } catch (e: Exception) {
                LOGGER.log("Error reading active notifications: ${e.message}")
                emptyList()
            }
        }

        fun dismissActiveNotification(key: String): Boolean {
            val service = serviceRef?.get() ?: return false
            return try {
                service.cancelNotification(key)
                true
            } catch (e: Exception) {
                LOGGER.log("Error dismissing notification $key: ${e.message}")
                false
            }
        }

        fun clearAllActiveNotifications(): Boolean {
            val service = serviceRef?.get() ?: return false
            return try {
                service.activeNotifications
                    ?.filter { it.packageName != service.packageName && !it.isOngoing }
                    ?.forEach { service.cancelNotification(it.key) }
                true
            } catch (e: Exception) {
                LOGGER.log("Error clearing active notifications: ${e.message}")
                false
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        serviceRef = WeakReference(this)
        AppEventLog.log(this, "SERVICE", "Notification listener connected")
        ActiveNotiWidgetProvider.refreshAllWidgets(this)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        serviceRef = null
        AppEventLog.log(this, "SERVICE", "Notification listener disconnected")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        serviceRef = WeakReference(this)

        if (shouldIgnoreNotification(sbn)) {
            return
        }

        val safeSbn = sbn!!

        if (!NotificationFloodGuard.shouldAllow(safeSbn.packageName, context = this)) {
            return
        }

        notiExecutor.execute {
            val notificationExtras = safeSbn.notification.extras ?: return@execute

            val notificationData = getNotificationFromExtras(notificationExtras)

            if (notificationData.title.isEmpty() && notificationData.text.isEmpty()) {
                return@execute
            }

            val subText = notificationExtras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.takeIf { it.isNotBlank() }
            val category = safeSbn.notification.category?.takeIf { it.isNotBlank() }
            val channelId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeSbn.notification.channelId?.takeIf { it.isNotBlank() }
            } else null

            if (NotificationRuleManager.shouldDropNotification(
                    packageName = safeSbn.packageName,
                    title = notificationData.title,
                    text = notificationData.text,
                    subText = subText,
                    category = category,
                    channelId = channelId,
                    isRemoval = false
                )
            ) {
                suppressedWidgetKeys.add(safeSbn.key)
                ActiveNotiWidgetProvider.refreshAllWidgets(this)
                return@execute
            }
            suppressedWidgetKeys.remove(safeSbn.key)

            val currentNotiData = LastNotiData(
                notificationData.title,
                notificationData.text,
                safeSbn.notification.`when`
            )

            val lastNotification = recentNotificationsCache[safeSbn.packageName]

            if (lastNotification == currentNotiData) {
                return@execute
            }

            if (lastNotification != null) {
                val isSameContent =
                    currentNotiData.title == lastNotification.title && currentNotiData.text == lastNotification.text

                if (isSameContent && currentNotiData.date - lastNotification.date <= DUPLICATE_NOTIFICATION_TIME_WINDOW_MS) {
                    return@execute
                }
            }

            val entityDeleted =
                searchDeletedNot(
                    safeSbn.packageName,
                    safeSbn.notification.`when`,
                    notificationData.title,
                    notificationData.text
                )

            if (entityDeleted != null) {
                entityDeleted.isDeleted = true
                MyApplication.notifications.put(entityDeleted)
                sendNotification(this, entityDeleted.title, entityDeleted.text)
                return@execute
            }

            if (!packageNameExists(safeSbn.packageName)) {
                MyApplication.packageNames.put(createPackageName(safeSbn.packageName))
            }

            val imagePath = NotificationImageUtils.extractAndSaveNotificationImage(this, safeSbn)

            val notification = createNotification(
                safeSbn.packageName,
                notificationData.title,
                safeSbn.notification.`when`,
                notificationData.text,
                notificationData.bigText,
                notificationData.conversationTitle,
                notificationData.infoText,
                notificationData.peopleList,
                notificationData.titleBig,
                imagePath,
                subText,
                category,
                channelId
            )

            if (notification != null) {
                LOGGER.log("SAVED NOTIFICATION: $notification")

                MyApplication.notifications.put(notification)
                StorageLimitUtils.enforceIfNeededThrottled(this)
            }

            recentNotificationsCache.put(
                safeSbn.packageName,
                currentNotiData
            )
            ActiveNotiWidgetProvider.refreshAllWidgets(this)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        serviceRef = WeakReference(this)
        sbn?.key?.let { suppressedWidgetKeys.remove(it) }
        ActiveNotiWidgetProvider.refreshAllWidgets(this)
        if (shouldIgnoreNotification(sbn)) {
            return
        }

        val safeSbn = sbn!!

        notiExecutor.execute {
            val notificationExtras = safeSbn.notification?.extras ?: return@execute

            val notificationData = getNotificationFromExtras(notificationExtras)
            val subText = notificationExtras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.takeIf { it.isNotBlank() }
            val category = safeSbn.notification.category?.takeIf { it.isNotBlank() }
            val channelId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeSbn.notification.channelId?.takeIf { it.isNotBlank() }
            } else null

            if (NotificationRuleManager.shouldDropNotification(
                    packageName = safeSbn.packageName,
                    title = notificationData.title,
                    text = notificationData.text,
                    subText = subText,
                    category = category,
                    channelId = channelId,
                    isRemoval = true
                )
            ) {
                return@execute
            }

            val entity =
                searchOneNot(
                    safeSbn.packageName,
                    notificationData.title,
                    safeSbn.notification.`when`,
                    notificationData.text
                )

            if (entity != null) {
                return@execute
            }

            if (notificationData.title.isNotEmpty() || notificationData.text.isNotEmpty()) {
                val deletedNotification =
                    safeSbn.let {
                        createNotificationDeleted(
                            it.packageName,
                            notificationData.title,
                            it.notification.`when`,
                            notificationData.text,
                            notificationData.bigText,
                            notificationData.conversationTitle,
                            notificationData.infoText,
                            notificationData.peopleList,
                            notificationData.titleBig,
                            notificationExtras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.takeIf { s -> s.isNotBlank() },
                            it.notification.category?.takeIf { c -> c.isNotBlank() },
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) it.notification.channelId?.takeIf { ch -> ch.isNotBlank() } else null
                        )
                    }

                if (deletedNotification != null) {
                    MyApplication.notifications.put(deletedNotification)
                    sendNotification(this, deletedNotification.title, deletedNotification.text)
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        notiExecutor.shutdown()
    }

    private fun shouldIgnoreNotification(sbn: StatusBarNotification?): Boolean {
        if (sbn == null) return true
        if ((sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return true
        if (!MySharedPref.getIsRecordNotificationsEnabled()) return true
        if (isAutoBlacklistedNotification(sbn)) return true
        if (shouldDropByPackage(sbn.packageName)) return true
        if (shouldDropByDefaultBlacklist(sbn)) return true
        return false
    }

    private fun getNotificationFromExtras(notificationExtras: Bundle): NotificationData {
        val title =
            notificationExtras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()

        val conversationTitle =
            notificationExtras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
                ?.toString()
                .orEmpty()

        val text =
            notificationExtras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()

        val bigText =
            notificationExtras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                .orEmpty()

        val infoText =
            notificationExtras.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString()
                .orEmpty()

        val titleBig =
            notificationExtras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()
                .orEmpty()

        val peopleList = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                notificationExtras.getCharSequenceArrayList(Notification.EXTRA_PEOPLE_LIST)
                    ?.toString().orEmpty()
            } catch (e: ClassCastException) {
                LOGGER.log("error casting: ${e.stackTraceToString()}")
            }
        } else {
            String()
        }

        return NotificationData(
            title = title,
            text = text,
            bigText = bigText,
            conversationTitle = conversationTitle,
            infoText = infoText,
            peopleList = peopleList as String,
            titleBig = titleBig
        )
    }
}
