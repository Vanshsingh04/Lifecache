package com.lifecache.ingest

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.lifecache.data.SignalStore
import com.lifecache.engine.Signal
import com.lifecache.engine.SignalType

/**
 * Captures chat messages (WhatsApp, Telegram, Google Messages, Slack…) from notifications
 * as they arrive, so message signals exist even where SMS isn't used. Stored locally only.
 */
class MessageListener : NotificationListenerService() {

    private val chatApps = mapOf(
        "com.whatsapp" to "WhatsApp",
        "com.whatsapp.w4b" to "WhatsApp Business",
        "org.telegram.messenger" to "Telegram",
        "com.google.android.apps.messaging" to "Messages",
        "com.Slack" to "Slack",
        "com.instagram.android" to "Instagram",
        "com.discord" to "Discord",
        "com.google.android.gm" to "Gmail"
    )

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val app = chatApps[sbn.packageName] ?: return
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return
        if (text.matches(Regex("\\d+ new messages?.*"))) return
        SignalStore(applicationContext).appendLive(
            Signal(
                id = "ntf_${sbn.packageName}_${sbn.postTime}",
                type = SignalType.MESSAGE,
                timestamp = sbn.postTime,
                title = app,
                detail = text.take(300),
                source = "$app notification",
                meta = mapOf("contact" to title, "direction" to "received", "app" to app)
            )
        )
    }
}
