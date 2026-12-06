package com.acquiring.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState as SessionPlaybackState
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Title and subtitle shown on the media notification and lock screen. */
internal data class PlaybackNowPlaying(val title: String = "", val subtitle: String? = null)

/**
 * What the media service should do for one snapshot of the controller. Kept free of
 * Android types so the rules can be unit tested.
 */
internal enum class MediaServiceMode {
    /** Stop the service and remove its notification. */
    STOPPED,

    /** Foreground media playback: ongoing notification, wake lock held. */
    PLAYING,

    /** Playback paused; the notification stays, dismissible, with a play button. */
    PAUSED
}

internal fun mediaServiceMode(
    backgroundEnabled: Boolean,
    ownerAttached: Boolean,
    phase: PlaybackPhase
): MediaServiceMode = when {
    !backgroundEnabled || !ownerAttached -> MediaServiceMode.STOPPED
    phase == PlaybackPhase.PLAYING || phase == PlaybackPhase.BUFFERING -> MediaServiceMode.PLAYING
    else -> MediaServiceMode.PAUSED
}

/** Everything the notification and media session show. */
internal data class MediaServiceSnapshot(
    val mode: MediaServiceMode,
    val nowPlaying: PlaybackNowPlaying
)

/**
 * One value per change the notification can show. The engine publishes its playhead
 * after every audio block (well over 100 times a second); rebuilding the notification
 * and session for each of those kept the main thread, system_server and System UI busy
 * for the whole of background playback.
 */
internal fun mediaServiceSnapshots(
    state: Flow<PlaybackState>,
    backgroundEnabled: Flow<Boolean>,
    ownerAttached: Flow<Boolean>,
    nowPlaying: Flow<PlaybackNowPlaying>
): Flow<MediaServiceSnapshot> = combine(
    state.map { it.phase }.distinctUntilChanged(),
    backgroundEnabled,
    ownerAttached,
    nowPlaying
) { phase, enabled, attached, now ->
    MediaServiceSnapshot(mediaServiceMode(enabled, attached, phase), now)
}.distinctUntilChanged()

/**
 * Foreground media-playback service. It only publishes the notification and
 * [MediaSession] for the process's one [PlaybackController] engine, so the
 * transport, audio focus and noisy-route handling stay in one place. The service
 * runs only while the "background playback" switch is on.
 */
internal class PlaybackMediaService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: MediaSession? = null
    private var observer: Job? = null
    private var pausedIdleJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var inForeground = false
    // Built once: each PendingIntent lookup is a call into system_server.
    private val playIntent by lazy { actionIntent(ACTION_PLAY) }
    private val pauseIntent by lazy { actionIntent(ACTION_PAUSE) }
    private val stopIntent by lazy { actionIntent(ACTION_STOP) }
    private val contentIntent by lazy { openAppIntent() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.playback_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.playback_channel_description)
                setShowBadge(false)
            }
        )
        session = MediaSession(this, "AcquiringPlayback").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = PlaybackController.play()
                override fun onPause() = PlaybackController.pause()
                override fun onStop() {
                    PlaybackController.pause()
                    shutDown()
                }
            })
            setSessionActivity(contentIntent)
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> PlaybackController.play()
            ACTION_PAUSE -> PlaybackController.pause()
            ACTION_STOP -> {
                PlaybackController.pause()
                shutDown()
                return START_NOT_STICKY
            }
        }
        if (intent?.action == ACTION_START && !inForeground) {
            // startForegroundService() obliges a startForeground() call right away,
            // whatever the transport looks like; the observer below then demotes or
            // stops the service if playback is not actually running.
            val now = PlaybackController.nowPlaying.value
            publishSession(playing = true, now)
            if (!promote(buildNotification(playing = true, now))) {
                shutDown()
                return START_NOT_STICKY
            }
            acquireWakeLock()
        }
        if (observer == null) {
            observer = scope.launch {
                mediaServiceSnapshots(
                    PlaybackController.state,
                    PlaybackController.backgroundPlayback,
                    PlaybackController.ownerAttached,
                    PlaybackController.nowPlaying
                ).collect { snapshot ->
                    if (snapshot.mode == MediaServiceMode.STOPPED) shutDown() else render(snapshot)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        pausedIdleJob?.cancel()
        pausedIdleJob = null
        observer?.cancel()
        scope.cancel()
        releaseWakeLock()
        session?.run {
            isActive = false
            release()
        }
        session = null
        super.onDestroy()
    }

    /** Returns false only when the first foreground promotion was refused. */
    private fun render(snapshot: MediaServiceSnapshot): Boolean {
        val playing = snapshot.mode == MediaServiceMode.PLAYING
        publishSession(playing, snapshot.nowPlaying)
        val notification = buildNotification(playing, snapshot.nowPlaying)
        var ok = true
        if (playing) {
            pausedIdleJob?.cancel()
            pausedIdleJob = null
            acquireWakeLock()
            ok = promote(notification)
        } else {
            releaseWakeLock()
            if (inForeground) {
                // Keep the notification, but let the user swipe it away.
                stopForeground(STOP_FOREGROUND_DETACH)
                inForeground = false
            }
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
            // Stop the service automatically if left paused so it does not stay resident forever.
            if (pausedIdleJob?.isActive != true) {
                pausedIdleJob = scope.launch {
                    delay(PAUSED_IDLE_TIMEOUT_MS)
                    shutDown()
                }
            }
        }
        return ok
    }

    private fun promote(notification: Notification): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            inForeground = true
            true
        } catch (error: RuntimeException) {
            // Android 12+ refuses a background start; a resume from a notification
            // button can race that rule. Playback still runs, just without promotion.
            Log.w(TAG, "foreground promotion refused", error)
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
            inForeground
        }
    }

    private fun shutDown() {
        pausedIdleJob?.cancel()
        pausedIdleJob = null
        observer?.cancel()
        observer = null
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        inForeground = false
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        stopSelf()
    }

    private fun publishSession(playing: Boolean, now: PlaybackNowPlaying) {
        session?.run {
            setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, now.title.ifBlank { getString(R.string.app_name) })
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, now.subtitle)
                    .build()
            )
            setPlaybackState(
                SessionPlaybackState.Builder()
                    .setActions(
                        SessionPlaybackState.ACTION_PLAY or SessionPlaybackState.ACTION_PAUSE or
                            SessionPlaybackState.ACTION_PLAY_PAUSE or SessionPlaybackState.ACTION_STOP
                    )
                    .setState(
                        if (playing) SessionPlaybackState.STATE_PLAYING else SessionPlaybackState.STATE_PAUSED,
                        SessionPlaybackState.PLAYBACK_POSITION_UNKNOWN,
                        if (playing) 1f else 0f
                    )
                    .build()
            )
        }
    }

    private fun buildNotification(playing: Boolean, now: PlaybackNowPlaying): Notification {
        val toggle = if (playing) {
            Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_notification_pause),
                getString(R.string.playback_action_pause),
                pauseIntent
            )
        } else {
            Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_notification_play),
                getString(R.string.playback_action_play),
                playIntent
            )
        }.build()
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_playback)
            .setContentTitle(now.title.ifBlank { getString(R.string.app_name) })
            .setContentText(now.subtitle)
            .setContentIntent(contentIntent)
            .setDeleteIntent(stopIntent)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(playing)
            .addAction(toggle)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_notification_stop),
                    getString(R.string.playback_action_stop),
                    stopIntent
                ).build()
            )
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session?.sessionToken)
                    .setShowActionsInCompactView(0, 1)
            )
            .apply {
                if (Build.VERSION.SDK_INT >= 31) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
            }
            .build()
    }

    private fun actionIntent(action: String): PendingIntent = PendingIntent.getService(
        this,
        action.hashCode(),
        Intent(this, PlaybackMediaService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun openAppIntent(): PendingIntent {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
            ?: Intent(this, MainActivity::class.java)
        return PendingIntent.getActivity(
            this,
            0,
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun acquireWakeLock() {
        val lock = wakeLock ?: getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "acquiring:playback")
            .apply { setReferenceCounted(false) }
            .also { wakeLock = it }
        lock.acquire(WAKE_LOCK_TIMEOUT_MS)
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
    }

    companion object {
        private const val TAG = "PlaybackMediaService"
        const val CHANNEL_ID = "playback_media"
        const val NOTIFICATION_ID = 4107
        const val ACTION_START = "com.acquiring.android.playback.START"
        const val ACTION_PLAY = "com.acquiring.android.playback.PLAY"
        const val ACTION_PAUSE = "com.acquiring.android.playback.PAUSE"
        const val ACTION_STOP = "com.acquiring.android.playback.STOP"

        /** Renewable upper bound per playback state update so a stalled lock cannot linger for hours. */
        private const val WAKE_LOCK_TIMEOUT_MS = 60L * 60 * 1000

        /** Shut down a detached paused service after 10 minutes of inactivity. */
        private const val PAUSED_IDLE_TIMEOUT_MS = 10L * 60 * 1000

        /** Call while the app is visible, as Android 12+ forbids foreground starts from the background. */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, PlaybackMediaService::class.java).setAction(ACTION_START)
                )
            } catch (error: RuntimeException) {
                Log.w(TAG, "service start refused", error)
            }
        }
    }
}
