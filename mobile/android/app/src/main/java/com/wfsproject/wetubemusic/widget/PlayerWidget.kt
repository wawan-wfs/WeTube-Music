package com.wfsproject.wetubemusic.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.widget.RemoteViews
import coil.imageLoader
import coil.request.ImageRequest
import coil.transform.RoundedCornersTransformation
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.MainActivity
import com.wfsproject.wetubemusic.R
import com.wfsproject.wetubemusic.localized
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** What's playing, with its controls, on the home screen. */
class PlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        App.app.scope.launch { show(App.app) }
    }

    override fun onEnabled(context: Context) = follow(App.app)

    override fun onReceive(context: Context, intent: Intent) {
        val player = App.app.player
        when (intent.action) {
            TOGGLE -> player.toggle()
            NEXT -> player.next()
            PREVIOUS -> player.previous()
            else -> super.onReceive(context, intent)
        }
    }

    companion object {
        private const val TOGGLE = "com.wfsproject.wetubemusic.TOGGLE"
        private const val NEXT = "com.wfsproject.wetubemusic.NEXT"
        private const val PREVIOUS = "com.wfsproject.wetubemusic.PREVIOUS"

        /** Keeps the widgets with the player. Nothing starts for someone who has none. */
        fun follow(app: App) {
            app.scope.launch {
                if (ids(app).isEmpty()) return@launch
                combine(app.player.queue, app.player.playing) { q, p -> q.current to p }.distinctUntilChanged().collectLatest { show(app) }
            }
        }

        private fun ids(app: App) = AppWidgetManager.getInstance(app).getAppWidgetIds(ComponentName(app, PlayerWidget::class.java))

        private suspend fun show(app: App) {
            val t = app.player.queue.value.current
            val playing = app.player.playing.value
            val c = app.localized()
            val views = RemoteViews(app.packageName, R.layout.widget)
            views.setTextViewText(R.id.title, t?.title ?: c.getString(R.string.app_name))
            views.setTextViewText(R.id.artist, t?.artistLine ?: c.getString(R.string.nothing_playing))
            views.setImageViewResource(R.id.toggle, if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            views.setContentDescription(R.id.toggle, c.getString(if (playing) R.string.pause else R.string.play))
            views.setContentDescription(R.id.next, c.getString(R.string.next))
            views.setContentDescription(R.id.previous, c.getString(R.string.previous))
            for ((id, action) in listOf(R.id.toggle to TOGGLE, R.id.next to NEXT, R.id.previous to PREVIOUS)) {
                views.setOnClickPendingIntent(id, PendingIntent.getBroadcast(app, id, Intent(app, PlayerWidget::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE))
                views.setViewVisibility(id, if (t == null) View.GONE else View.VISIBLE)
            }
            views.setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java).putExtra(MainActivity.SHOW_PLAYER, t != null), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            val cover = t?.cover(300)?.let { url ->
                (app.imageLoader.execute(ImageRequest.Builder(app).data(url).size(240).allowHardware(false).transformations(RoundedCornersTransformation(24f)).build()).drawable as? BitmapDrawable)?.bitmap
            }
            if (cover != null) views.setImageViewBitmap(R.id.cover, cover) else views.setImageViewResource(R.id.cover, R.drawable.logo)
            AppWidgetManager.getInstance(app).updateAppWidget(ComponentName(app, PlayerWidget::class.java), views)
        }
    }
}
