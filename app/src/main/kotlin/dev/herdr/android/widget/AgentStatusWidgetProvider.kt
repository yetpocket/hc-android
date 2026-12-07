package dev.herdr.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import dev.herdr.android.MainActivity
import dev.herdr.android.R

/**
 * Android Home Screen Widget displaying live Herdr coding agent status counts
 * (Blocked / Working / Done) and active host badge.
 */
class AgentStatusWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val host = prefs.getString(KEY_HOST, "Demo") ?: "Demo"
        val blocked = prefs.getInt(KEY_BLOCKED, 0)
        val working = prefs.getInt(KEY_WORKING, 0)
        val done = prefs.getInt(KEY_DONE, 0)

        for (id in appWidgetIds) {
            val views = buildViews(context, host, blocked, working, done)
            appWidgetManager.updateAppWidget(id, views)
        }
    }

    companion object {
        private const val PREFS_NAME = "hc_agent_widget"
        private const val KEY_HOST = "host"
        private const val KEY_BLOCKED = "blocked"
        private const val KEY_WORKING = "working"
        private const val KEY_DONE = "done"

        fun pushUpdate(context: Context, host: String, blocked: Int, working: Int, done: Int) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString(KEY_HOST, host)
                .putInt(KEY_BLOCKED, blocked)
                .putInt(KEY_WORKING, working)
                .putInt(KEY_DONE, done)
                .apply()

            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, AgentStatusWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val views = buildViews(context, host, blocked, working, done)
            ids.forEach { mgr.updateAppWidget(it, views) }
        }

        private fun buildViews(
            context: Context,
            host: String,
            blocked: Int,
            working: Int,
            done: Int,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_agent_status)
            views.setTextViewText(R.id.widget_host, host)
            views.setTextViewText(R.id.widget_blocked, "● $blocked Blocked")
            views.setTextViewText(R.id.widget_working, "◐ $working Working")
            views.setTextViewText(R.id.widget_done, "✓ $done Done")

            val launch = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                context,
                7502,
                launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, pi)
            return views
        }
    }
}
