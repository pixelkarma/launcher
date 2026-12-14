package app.minimallauncher.demo

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Reads current badge eligibility from Android. Notification state stays in memory. */
class NotificationDotsService : NotificationListenerService() {
    companion object {
        private var connectedService: NotificationDotsService? = null
        internal var onBadgesChanged: (() -> Unit)? = null

        internal fun hasAccess(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < 27) return connectedService != null
            val manager = context.getSystemService(NotificationManager::class.java)
            return manager.isNotificationListenerAccessGranted(
                ComponentName(context, NotificationDotsService::class.java)
            )
        }

        internal fun packagesWithBadges(): Set<String> = connectedService?.readBadges().orEmpty()
    }

    override fun onListenerConnected() {
        connectedService = this
        onBadgesChanged?.invoke()
    }

    override fun onListenerDisconnected() {
        if (connectedService === this) {
            connectedService = null
            onBadgesChanged?.invoke()
        }
    }

    override fun onDestroy() {
        onListenerDisconnected()
        super.onDestroy()
    }

    override fun onNotificationPosted(notification: StatusBarNotification) {
        onBadgesChanged?.invoke()
    }

    override fun onNotificationRemoved(notification: StatusBarNotification) {
        onBadgesChanged?.invoke()
    }

    override fun onNotificationRankingUpdate(rankingMap: RankingMap) {
        onBadgesChanged?.invoke()
    }

    private fun readBadges(): Set<String> {
        return try {
            val rankings = currentRanking
            val ranking = Ranking()
            activeNotifications.orEmpty().mapNotNullTo(mutableSetOf()) { notification ->
                val eligible = Build.VERSION.SDK_INT < 26 ||
                    (rankings?.getRanking(notification.key, ranking) == true && ranking.canShowBadge())
                notification.packageName.takeIf { eligible && notification.user == Process.myUserHandle() }
            }
        } catch (_: SecurityException) {
            // Access can be revoked between a listener callback and the query.
            emptySet()
        }
    }
}
