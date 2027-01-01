package org.readera.openreadera.tts

import android.app.*
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.PowerManager
import org.readera.openreadera.MainActivity

class NarrationService : Service() {
    private var controller: MediaController? = null
    private val wake by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Axiom:Narration")
    }
    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = refresh()
        override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()
        override fun onSessionDestroyed() = stopSelf()
    }

    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        @Suppress("DEPRECATION")
        val token = intent?.getParcelableExtra<MediaSession.Token>("token")
        if (token != null) {
            controller?.unregisterCallback(callback)
            controller = MediaController(this, token).also { it.registerCallback(callback) }
            refresh()
        } else {
            val controls = controller?.transportControls
            when (intent?.action) {
                "play" -> controls?.play()
                "pause" -> controls?.pause()
                "next" -> controls?.skipToNext()
                "previous" -> controls?.skipToPrevious()
                "stop" -> controls?.stop()
            }
            if (controls == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun refresh() {
        val session = controller ?: return
        val playing = session.playbackState?.state == PlaybackState.STATE_PLAYING
        val meta = session.metadata
        val channel = "narration"
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channel, "Lectura en voz alta", NotificationManager.IMPORTANCE_LOW))
        }
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), flags)
        fun action(id: String, icon: Int, label: String) = Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, icon), label,
            PendingIntent.getService(this, 0, Intent(this, NarrationService::class.java).setAction(id), flags)
        ).build()
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channel) else Notification.Builder(this)
        val notification = builder.setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Axiom")
            .setContentText(meta?.getString(MediaMetadata.METADATA_KEY_ARTIST))
            .setLargeIcon(meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART))
            .setContentIntent(open).setOnlyAlertOnce(true).setOngoing(playing)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0,1,2))
            .addAction(action("previous", android.R.drawable.ic_media_previous, "Anterior"))
            .addAction(if (playing) action("pause", android.R.drawable.ic_media_pause, "Pausar")
                else action("play", android.R.drawable.ic_media_play, "Reanudar"))
            .addAction(action("next", android.R.drawable.ic_media_next, "Siguiente"))
            .addAction(action("stop", android.R.drawable.ic_menu_close_clear_cancel, "Detener"))
            .build()
        startForeground(7814, notification)
        if (playing && !wake.isHeld) wake.acquire()
        if (!playing && wake.isHeld) wake.release()
    }

    override fun onDestroy() {
        controller?.unregisterCallback(callback)
        if (wake.isHeld) wake.release()
        super.onDestroy()
    }
}
