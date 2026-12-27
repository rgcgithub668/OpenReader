package com.openreader.app.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat as MediaNotificationCompat
import com.openreader.app.MainActivity
import com.openreader.app.OpenReaderApp
import com.openreader.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 后台播放前台服务：持有通知 + MediaSession（锁屏 / 耳机 / 车机按键），
 * 观察 PlaybackEngine 状态刷新界面；退出阅读页、返回桌面、锁屏都不影响朗读。
 */
class PlaybackService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var engine: PlaybackEngine
    private lateinit var session: MediaSessionCompat
    private var foregroundStarted = false

    override fun onCreate() {
        super.onCreate()
        engine = (application as OpenReaderApp).graph.engine
        createChannel()

        session = MediaSessionCompat(this, "OpenReader").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = engine.play()
                override fun onPause() = engine.pause()
                override fun onStop() = stopPlayback()
                override fun onSkipToNext() = engine.nextChapter()
                override fun onSkipToPrevious() = engine.prevChapter()
            })
            isActive = true
        }

        scope.launch {
            engine.state.collect { s ->
                if (foregroundStarted) {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(NOTIF_ID, buildNotification(s))
                }
                updateSession(s)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> engine.play()
            ACTION_PAUSE -> engine.pause()
            ACTION_TOGGLE -> engine.toggle()
            ACTION_PREV_CHAPTER -> engine.prevChapter()
            ACTION_NEXT_CHAPTER -> engine.nextChapter()
            ACTION_STOP -> {
                engine.stop()
                stopSelf()
                return START_NOT_STICKY
            }
        }
        ensureForeground()
        return START_NOT_STICKY
    }

    private fun ensureForeground() {
        val s = engine.state.value
        val notification = buildNotification(s)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                } else {
                    0
                }
                ServiceCompat.startForeground(this, NOTIF_ID, notification, type)
            } else {
                startForeground(NOTIF_ID, notification)
            }
            foregroundStarted = true
        } catch (e: Exception) {
            // Android 12+ 从后台启动前台服务会被拒绝；此时结束服务，避免崩溃
            stopSelf()
        }
    }

    private fun stopPlayback() {
        engine.stop()
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!engine.state.value.playing) {
            engine.stop()
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        foregroundStarted = false
        scope.cancel()
        try {
            session.isActive = false
            session.release()
        } catch (e: Exception) {
        }
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (e: Exception) {
        }
        super.onDestroy()
    }

    // ---------------- 通知与 MediaSession ----------------

    private fun buildNotification(s: PlaybackState): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            flags
        )
        val prevIntent = servicePending(ACTION_PREV_CHAPTER, 1, flags)
        val toggleIntent = servicePending(ACTION_TOGGLE, 2, flags)
        val nextIntent = servicePending(ACTION_NEXT_CHAPTER, 3, flags)
        val stopIntent = servicePending(ACTION_STOP, 4, flags)
        val playing = s.playing

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(s.bookTitle.ifBlank { "OpenReader" })
            .setContentText(
                when {
                    s.previewingVoice != null -> "试听中…"
                    s.chapterTitle.isNotBlank() -> s.chapterTitle
                    else -> "听书"
                }
            )
            .setContentIntent(contentIntent)
            .setDeleteIntent(stopIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(playing)
            .setSilent(true)
            .addAction(android.R.drawable.ic_media_previous, "上一章", prevIntent)
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "暂停" else "播放",
                toggleIntent
            )
            .addAction(android.R.drawable.ic_media_next, "下一章", nextIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止", stopIntent)
            .setStyle(
                MediaNotificationCompat.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        return builder.build()
    }

    private fun servicePending(action: String, requestCode: Int, flags: Int): PendingIntent {
        val intent = Intent(this, PlaybackService::class.java).setAction(action)
        return PendingIntent.getService(this, requestCode, intent, flags)
    }

    private fun updateSession(s: PlaybackState) {
        try {
            session.setMetadata(
                MediaMetadataCompat.Builder()
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, s.bookTitle)
                    .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, s.chapterTitle)
                    .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, "OpenReader")
                    .build()
            )
            val state = if (s.playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
            session.setPlaybackState(
                PlaybackStateCompat.Builder()
                    .setActions(
                        PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                            PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP or
                            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
                    )
                    .setState(state, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, if (s.playing) 1f else 0f)
                    .build()
            )
        } catch (e: Exception) {
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(CHANNEL_ID, "后台播放", NotificationManager.IMPORTANCE_LOW).apply {
                description = "听书播放控制"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "playback"
        const val NOTIF_ID = 1001
        const val ACTION_SYNC = "com.openreader.app.action.SYNC"
        const val ACTION_PLAY = "com.openreader.app.action.PLAY"
        const val ACTION_PAUSE = "com.openreader.app.action.PAUSE"
        const val ACTION_TOGGLE = "com.openreader.app.action.TOGGLE"
        const val ACTION_PREV_CHAPTER = "com.openreader.app.action.PREV_CHAPTER"
        const val ACTION_NEXT_CHAPTER = "com.openreader.app.action.NEXT_CHAPTER"
        const val ACTION_STOP = "com.openreader.app.action.STOP"

        fun start(context: Context) {
            try {
                val intent = Intent(context, PlaybackService::class.java).setAction(ACTION_SYNC)
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                // 无法启动前台服务时不崩溃，朗读仍在当前进程继续
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, PlaybackService::class.java))
            } catch (e: Exception) {
            }
        }
    }
}
