package com.todoapp.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** A small home-screen button: tap it and a note sheet opens right there. */
class QuickNoteWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
        Lang.load(ctx)
        val views = RemoteViews(ctx.packageName, R.layout.widget_quicknote)
        views.setTextViewText(R.id.quick_text, "✏️  " + Lang.t("ملاحظة سريعة", "Quick note"))
        val pi = PendingIntent.getActivity(
            ctx, 2, Intent(ctx, QuickNoteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.quick_root, pi)
        manager.updateAppWidget(ids, views)
    }
}
