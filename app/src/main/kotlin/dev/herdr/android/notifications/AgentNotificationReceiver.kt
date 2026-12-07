package dev.herdr.android.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import dev.herdr.android.MainActivity

/**
 * Android agent notification channel & action receiver:
 * surfaces Blocked / Done coding agents with one-tap Approve / Deny actions.
 */
class AgentNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val address = intent.getStringExtra(EXTRA_TERMINAL_ADDRESS) ?: return
        val action = intent.action ?: return
        when (action) {
            ACTION_APPROVE -> onQuickAction?.invoke(address, true)
            ACTION_DENY -> onQuickAction?.invoke(address, false)
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(address.hashCode())
    }

    companion object {
        const val CHANNEL_ID = "herdr_agent_alerts"
        const val ACTION_APPROVE = "dev.herdr.android.ACTION_AGENT_APPROVE"
        const val ACTION_DENY = "dev.herdr.android.ACTION_AGENT_DENY"
        const val EXTRA_TERMINAL_ADDRESS = "terminal_address"

        @Volatile
        var onQuickAction: ((address: String, approve: Boolean) -> Unit)? = null

        fun ensureChannel(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Herdr Agent Alerts",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Notifications when coding agents need approval or finish tasks"
            }
            nm.createNotificationChannel(channel)
        }

        fun notifyAgent(
            context: Context,
            address: String,
            title: String,
            body: String,
            isBlocked: Boolean,
        ) {
            ensureChannel(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_TERMINAL_ADDRESS, address)
            }
            val openPi = PendingIntent.getActivity(
                context,
                address.hashCode(),
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(openPi)
                .setPriority(NotificationCompat.PRIORITY_HIGH)

            if (isBlocked) {
                val approveIntent = Intent(context, AgentNotificationReceiver::class.java).apply {
                    action = ACTION_APPROVE
                    putExtra(EXTRA_TERMINAL_ADDRESS, address)
                }
                val denyIntent = Intent(context, AgentNotificationReceiver::class.java).apply {
                    action = ACTION_DENY
                    putExtra(EXTRA_TERMINAL_ADDRESS, address)
                }
                val approvePi = PendingIntent.getBroadcast(
                    context,
                    address.hashCode() + 1,
                    approveIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val denyPi = PendingIntent.getBroadcast(
                    context,
                    address.hashCode() + 2,
                    denyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                builder.addAction(0, "Approve", approvePi)
                builder.addAction(0, "Deny", denyPi)
            }

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            runCatching { nm?.notify(address.hashCode(), builder.build()) }
        }
    }
}
