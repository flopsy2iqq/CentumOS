package org.centumos.notes

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.service.quicksettings.TileService
import android.widget.RemoteViews

/** The notes on the home screen, pinned ones first. */
class NotesWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = manager.updateAppWidget(ids, view(context))

    companion object {
        fun update(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, NotesWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, view(context))
        }

        private fun view(context: Context): RemoteViews {
            val items = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1)
            for (note in Store.of(context).all().take(30)) {
                val row = RemoteViews(context.packageName, R.layout.widget_row)
                row.setTextViewText(R.id.title, Marks.title(note.text).ifEmpty { context.getString(R.string.no_title) })
                row.setTextViewText(R.id.preview, if (note.locked) context.getString(R.string.locked_note) else Marks.preview(note.text))
                row.setOnClickFillInIntent(R.id.row, Intent().setData(Uri.fromParts("note", note.id, null)))
                items.addItem(note.id.hashCode().toLong(), row)
            }
            return RemoteViews(context.packageName, R.layout.widget).apply {
                setRemoteAdapter(R.id.list, items.build())
                setEmptyView(R.id.list, R.id.empty)
                // The list fills in which note it is, so this intent has to stay open for changes. It can only lead to the own page.
                setPendingIntentTemplate(R.id.list, PendingIntent.getActivity(context, 1, Intent(context, EditActivity::class.java), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                setOnClickPendingIntent(R.id.add, PendingIntent.getActivity(context, 2, Intent(context, EditActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
                setOnClickPendingIntent(R.id.heading, PendingIntent.getActivity(context, 3, Intent(context, NotesActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            }
        }
    }
}

/** An empty sheet from the shade. */
class NoteTile : TileService() {
    override fun onClick() = startActivityAndCollapse(
        PendingIntent.getActivity(this, 4, Intent(this, EditActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE),
    )
}
