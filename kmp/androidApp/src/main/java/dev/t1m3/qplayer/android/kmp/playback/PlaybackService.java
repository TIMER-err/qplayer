package dev.t1m3.qplayer.android.kmp.playback;

import dev.t1m3.qplayer.android.kmp.QPlayerKmpApplication;
import dev.t1m3.qplayer.android.kmp.MainActivity;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;
import androidx.media.session.MediaButtonReceiver;

import dev.t1m3.qplayer.bridge.PlayerController;
import dev.t1m3.qplayer.bridge.PlaybackSnapshot;
import dev.t1m3.qplayer.i18n.I18n;
import dev.t1m3.qplayer.media.MediaId;
import dev.t1m3.qplayer.util.Logger;
import dev.t1m3.qplayer.android.kmp.R;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Foreground service that bridges {@link PlayerController} to the system media
 * session: lockscreen / notification / bluetooth transport controls, and — by
 * keeping the process foregrounded — uninterrupted background playback.
 *
 * <p>The controller is owned by {@link QPlayerKmpApplication} for the process; it
 * hands it over via {@link #attachController} and this service is poked
 * ({@link #ACTION_REFRESH}) through the controller's
 * {@link PlayerController.PlaybackListener} whenever playback changes. Metadata and
 * transport state come from one {@link PlayerController#playbackSnapshot()}, so
 * notifications never combine different track or playback revisions.
 *
 * <p>Audio focus and the becoming-noisy pause belong to the Media3 backend
 * (ExoPlayer handles both and reports them as external pauses), so unlike the
 * MediaPlayer-era service this one registers no noisy receiver of its own.
 */
public final class PlaybackService extends Service {

    public static final String ACTION_REFRESH = "dev.t1m3.qplayer.action.REFRESH";
    public static final String ACTION_TOGGLE_OVERLAY_LOCK = "dev.t1m3.qplayer.action.TOGGLE_OVERLAY_LOCK";
    private static final String CUSTOM_OVERLAY_LOCK = "TOGGLE_OVERLAY_LOCK";
    private static final String CUSTOM_FAVORITE = "dev.t1m3.qplayer.action.FAVORITE";
    private static final String FAVORITE_MEDIA_ID = "mediaId";
    private static final String FAVORITE_WAS_LIKED = "wasLiked";
    private static final String CHANNEL_ID = "qplayer.playback";
    /** Package-visible so {@link QPlayerKmpApplication}'s crash handler can cancel
     *  this notification without needing a live Service instance. */
    public static final int NOTIF_ID = 1;

    /** Set by the application before the service is started (same-process handoff). */
    private static volatile PlayerController controller;
    /** The host's listener that boot-starts this service; restored on destroy so a
     *  later play re-bootstraps. While the service lives it registers itself instead, so
     *  refreshes run in-process (no startForegroundService — which is barred from the
     *  background on Android 12+, the bug that left controls stuck after a focus pause). */
    private static volatile PlayerController.PlaybackListener bootstrapListener;
    private static volatile PlaybackService instance;

    private MediaSessionCompat session;
    private final PlayerController.PlaybackListener selfListener = this::onControllerChanged;
    private ScheduledExecutorService checkpointWorker;
    private LyriconBridge lyricon;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private final AtomicBoolean refreshQueued = new AtomicBoolean();
    private final Runnable refreshTask = this::runCoalescedRefresh;
    private boolean stopping;
    private boolean taskRemoved;
    private boolean foregroundStarted;
    private PlaybackSnapshot.Artwork artworkVersion;
    private int artworkSize;
    private Bitmap artwork;
    private long artworkGeneration;
    // What the session currently publishes. setMetadata copies the album-art Bitmap
    // into ashmem (and the compat conversion copies it again), so resubmitting
    // unchanged metadata on every transport change drove GC with native pressure.
    private String metadataKey;
    private Bitmap metadataArt;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        createChannel();
        session = new MediaSessionCompat(this, "qplayer");
        session.setCallback(new MediaSessionCompat.Callback() {
            @Override public void onPlay() {
                PlayerController c = controller;
                if (c != null) c.mediaResume();
            }
            @Override public void onPause() {
                PlayerController c = controller;
                if (c != null) c.mediaPause();
            }
            @Override public void onSkipToNext() {
                PlayerController c = controller;
                if (c != null) c.next();
            }
            @Override public void onSkipToPrevious() {
                PlayerController c = controller;
                if (c != null) c.prev();
            }
            @Override public void onSeekTo(long pos) {
                PlayerController c = controller;
                if (c != null) c.mediaSeek(pos);
            }
            @Override public void onStop() {
                PlayerController c = controller;
                if (c != null) c.mediaPause();
                clearNotification();
                stopSelf();
            }
            @Override public void onCustomAction(String action, Bundle extras) {
                if (CUSTOM_FAVORITE.equals(action) && extras != null) {
                    changeFavorite(extras.getString(FAVORITE_MEDIA_ID), extras.getBoolean(FAVORITE_WAS_LIKED));
                } else if (CUSTOM_OVERLAY_LOCK.equals(action)) {
                    OverlayLyricWindow.toggleLocked();
                    try { refresh(); } catch (Throwable e) {
                        Logger.error("PlaybackService: refresh failed: {}", e.toString());
                    }
                }
            }
        });
        session.setActive(true);
        // Android does not call onDestroy() for a low-memory process kill. Keep the
        // queue/position checkpoint close to the live play head so a rare kill loses
        // at most a few seconds instead of restoring the beginning of the track.
        checkpointWorker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "playback-checkpoint");
            t.setDaemon(true);
            return t;
        });
        checkpointWorker.scheduleWithFixedDelay(() -> {
            PlayerController current = controller;
            if (current != null && current.isPlaying()) current.saveSessionStateAsync();
        }, 15L, 15L, TimeUnit.SECONDS);
        lyricon = new LyriconBridge();
        lyricon.start(this);
        OverlayLyricWindow.attach(this);
        checkpointWorker.scheduleWithFixedDelay(() -> {
            LyriconBridge bridge = lyricon;
            if (bridge != null) bridge.pushPosition();
            OverlayLyricWindow.tick(controller);
        }, 100L, 100L, TimeUnit.MILLISECONDS);
        // Take over as the controller's listener so state changes refresh us directly,
        // in-process, instead of round-tripping through startForegroundService.
        PlayerController c = controller;
        if (c != null) {
            c.setPlaybackListener(selfListener);
            lyricon.bind(c);
        }
    }

    private void onControllerChanged() {
        if (stopping) return;
        if (refreshQueued.compareAndSet(false, true)) {
            main.post(refreshTask);
        }
    }

    private void runCoalescedRefresh() {
        refreshQueued.set(false);
        if (stopping) return;
        try {
            refresh();
        } catch (Throwable e) {
            Logger.error("PlaybackService: refresh failed: {}", e.toString());
        }
    }

    private void changeFavorite(String mediaId, boolean wasLiked) {
        PlayerController c = controller;
        if (c == null || mediaId == null) return;
        QPlayerKmpApplication app = (QPlayerKmpApplication) getApplication();
        app.getOwnerTasks().execute(() -> {
            var current = c.currentTrack();
            // Ignore a delayed press after changing songs or after the heart has changed state.
            if (current == null || !mediaId.equals(current.canonicalId())
                    || !c.isMediaLikeable(mediaId) || c.isMediaLiked(mediaId) != wasLiked) return;
            if (c.providerLoggedIn(MediaId.parse(mediaId).provider())) {
                c.toggleLikeMedia(mediaId);
            } else {
                main.post(() -> Toast.makeText(app, I18n.tr("toast.signInRequired"), Toast.LENGTH_SHORT).show());
            }
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (CUSTOM_FAVORITE.equals(action)) {
            if (controller == null) stopSelf(startId);
            else changeFavorite(intent.getStringExtra(FAVORITE_MEDIA_ID),
                    intent.getBooleanExtra(FAVORITE_WAS_LIKED, false));
            return START_NOT_STICKY;
        }
        // Hardware / bluetooth media buttons routed through the session callback.
        MediaButtonReceiver.handleIntent(session, intent);
        if (ACTION_TOGGLE_OVERLAY_LOCK.equals(action)) {
            OverlayLyricWindow.toggleLocked();
        }
        boolean widgetControl = PlaybackWidget.isControl(action);
        PlayerController c = controller;
        if (widgetControl && c == null) {
            // A launcher click may cold-start the process. Promote before restoring
            // the controller, which can read the saved queue and load plugins.
            startForeground(NOTIF_ID, buildNotification(null, false, null, 0));
            c = ((QPlayerKmpApplication) getApplication()).getBridge().getController();
        }
        if (c != null) {
            c.setPlaybackListener(selfListener);
            if (lyricon != null) lyricon.bind(c);
        }
        if (widgetControl && c != null) {
            PlaybackSnapshot snapshot = c.playbackSnapshot();
            if (snapshot.track() == null) {
                // A fresh install has nothing to control. Don't leave an idle service.
                startForeground(NOTIF_ID, buildNotification(null, false, null, 0));
                PlaybackWidget.update(this, snapshot, null, 0, false);
                stopSelf(startId);
                return START_NOT_STICKY;
            }
            // These controller methods already dispatch their mutations to its owner.
            switch (action) {
                case PlaybackWidget.PREVIOUS -> c.prev();
                case PlaybackWidget.TOGGLE -> c.toggle();
                case PlaybackWidget.NEXT -> c.next();
            }
        }
        try {
            refresh();
        } catch (Throwable e) {
            Logger.error("PlaybackService: refresh failed: {}", e.toString());
        }
        if (!foregroundStarted) {
            // Android requires startForeground() promptly after startForegroundService(),
            // even when controller is null or the service is already tearing down.
            try {
                startForeground(NOTIF_ID, buildNotification(null, false, null, 0));
                foregroundStarted = true;
            } catch (Throwable e) {
                Logger.error("PlaybackService: fallback startForeground failed: {}", e.toString());
            }
            if (stopping || controller == null) {
                clearNotification();
                stopSelf(startId);
                return START_NOT_STICKY;
            }
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        // Stop playback and release audio backend — called when the task is
        // swiped away (stopWithTask="true") or explicitly stopped.
        if (instance == this) instance = null;
        stopping = true;
        refreshQueued.set(false);
        main.removeCallbacks(refreshTask);
        foregroundStarted = false;
        artworkGeneration++;
        artworkVersion = null;
        artwork = null;
        metadataKey = null;
        metadataArt = null;
        if (checkpointWorker != null) {
            checkpointWorker.shutdownNow();
            checkpointWorker = null;
        }
        destroyLyricon();
        if (!taskRemoved) {
            OverlayLyricWindow.detach();
            PlayerController c = controller;
            if (c != null) {
                // Capture position/queue/playMode before anything below pauses/tears
                // playback down — the process-wide controller outlives the activity, so
                // this is the only save-on-real-exit this path gets.
                c.saveSessionStateAsync();
                c.setPlaybackListener(null);
                c.mediaPause();
                c.setPlaybackListener(bootstrapListener);
            }
        }
        session.setActive(false);
        session.release();
        // Explicit stop + cancel rather than relying on "destroying a foreground
        // service auto-clears its notification" — that contract isn't reliable
        // across OEM ROMs (MIUI/HyperOS, ColorOS, EMUI task-cleanup) and doesn't
        // hold at all if this method never runs (see onTaskRemoved / the crash
        // handler in QPlayerKmpApplication for the paths where it might not).
        clearNotification();
        if (!taskRemoved) refreshWidgets(this, false);
        super.onDestroy();
    }

    /** Connect the controller to the already-running playback service (or install the
     * bootstrap listener) without letting a recreated Activity steal the listener. */
    public static void attachController(PlayerController c,
                                        PlayerController.PlaybackListener bootstrap) {
        controller = c;
        bootstrapListener = bootstrap;
        PlaybackService live = instance;
        c.setPlaybackListener(live != null ? live.selfListener : bootstrap);
        if (live != null && live.lyricon != null) live.lyricon.bind(c);
    }

    public static boolean isRunning() {
        return instance != null;
    }

    /** Launcher refreshes must not create a player or start playback. Main thread only. */
    public static void refreshWidgets(Context context, boolean force) {
        PlayerController c = controller;
        PlaybackSnapshot snapshot = c != null ? c.playbackSnapshot() : null;
        PlaybackService live = instance;
        Bitmap art = live != null && snapshot != null && snapshot.track() != null
                && live.artworkVersion == snapshot.track().artwork() ? live.artwork : null;
        int accent = c != null ? parseHexColor(c.coverSeed.peek()) : 0;
        PlaybackWidget.update(context, snapshot, art, accent, force);
    }

    /** Rebuild the media notification if this service is already foregrounded.
     *  Used when overlay-lyric lock/enable changes outside a playback event. */
    public static void refreshIfRunning() {
        PlaybackService live = instance;
        if (live == null) return;
        live.onControllerChanged();
    }

    /** Swiping the task away from Recents calls this instead of a normal destroy
     *  on many OEM ROMs' aggressive task-cleanup, which doesn't reliably run
     *  onDestroy() afterward — stop the service outright here so the notification
     *  and foreground state never survive the task disappearing. */
    @Override
    public void onTaskRemoved(Intent rootIntent) {
        if (instance == this) instance = null;
        stopping = true;
        taskRemoved = true;
        refreshQueued.set(false);
        main.removeCallbacks(refreshTask);
        foregroundStarted = false;
        PlayerController c = controller;
        if (c != null) {
            // See onDestroy(): capture position/queue/playMode before pausing.
            c.saveSessionStateAsync();
            // Pause with no listener: neither an already-stopping Service nor its
            // bootstrap may refresh/recreate a notification after task removal.
            // A later Activity attach explicitly installs the new bootstrap.
            c.setPlaybackListener(null);
            c.mediaPause();
            // "Install updates on exit": the swipe is the exit.
            try {
                if (c.installStagedUpdateOnExit()) Logger.info("install on exit started from task removal");
            } catch (Throwable e) {
                Logger.warn("install on exit failed: {}", e.toString());
            }
        }
        destroyLyricon();
        OverlayLyricWindow.detach();
        clearNotification();
        refreshWidgets(this, false);
        stopSelf();
        super.onTaskRemoved(rootIntent);
    }

    private void clearNotification() {
        try {
            if (Build.VERSION.SDK_INT >= 24) {
                stopForeground(Service.STOP_FOREGROUND_REMOVE);
            } else {
                stopForeground(true);
            }
        } catch (Throwable ignored) {
        }
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_ID);
        } catch (Throwable ignored) {
        }
    }

    /** Rebuild metadata + playback state + notification from the controller. */
    private void refresh() {
        if (stopping) return;
        PlayerController c = controller;
        if (c == null) return;
        PlaybackSnapshot snapshot = c.playbackSnapshot();
        PlaybackSnapshot.TrackMetadata t = snapshot.track();
        boolean playing = snapshot.playing();
        long pos = snapshot.positionMs();
        long dur = snapshot.durationMs();

        Bitmap art = notificationArtwork(t != null ? t.artwork() : null);
        String key = t == null ? "" : t.canonicalId() + '\n' + nz(t.title()) + '\n' + nz(t.artist())
                + '\n' + nz(t.album()) + '\n' + dur;
        if (!key.equals(metadataKey) || art != metadataArt) {
            MediaMetadataCompat.Builder mb = new MediaMetadataCompat.Builder();
            if (t != null) {
                mb.putString(MediaMetadataCompat.METADATA_KEY_TITLE, nz(t.title()));
                mb.putString(MediaMetadataCompat.METADATA_KEY_ARTIST, nz(t.artist()));
                mb.putString(MediaMetadataCompat.METADATA_KEY_ALBUM, nz(t.album()));
                if (dur > 0) mb.putLong(MediaMetadataCompat.METADATA_KEY_DURATION, dur);
                if (art != null) mb.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art);
            }
            session.setMetadata(mb.build());
            metadataKey = key;
            metadataArt = art;
        }

        PlaybackStateCompat.Builder state = new PlaybackStateCompat.Builder()
                .setActions(PlaybackStateCompat.ACTION_PLAY
                        | PlaybackStateCompat.ACTION_PAUSE
                        | PlaybackStateCompat.ACTION_PLAY_PAUSE
                        | PlaybackStateCompat.ACTION_SKIP_TO_NEXT
                        | PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
                        | PlaybackStateCompat.ACTION_SEEK_TO
                        | PlaybackStateCompat.ACTION_STOP)
                .setState(playing ? PlaybackStateCompat.STATE_PLAYING : PlaybackStateCompat.STATE_PAUSED,
                        pos, playing ? 1f : 0f);
        if (t != null && t.likeable()) {
            state.addCustomAction(new PlaybackStateCompat.CustomAction.Builder(
                    CUSTOM_FAVORITE, favoriteLabel(t), favoriteIcon(t))
                    .setExtras(favoriteExtras(t))
                    .build());
        }
        if (OverlayLyricWindow.isWanted()) {
            boolean locked = OverlayLyricWindow.isLocked();
            state.addCustomAction(new PlaybackStateCompat.CustomAction.Builder(
                    CUSTOM_OVERLAY_LOCK,
                    I18n.tr(locked ? "notif.overlayLyric.unlock" : "notif.overlayLyric.lock"),
                    locked ? R.drawable.ic_overlay_unlock : R.drawable.ic_overlay_lock)
                    .build());
        }
        session.setPlaybackState(state.build());

        // Extract Monet seed from cover for notification accent (progress bar tint).
        String seedHex = c.coverSeed.peek();
        int accentColor = parseHexColor(seedHex);

        Notification n = buildNotification(t, playing, art, accentColor);
        // Stay foreground for the whole session — including while paused — so we never
        // need to re-promote from the background (Android 12+ forbids starting a FGS
        // from the background, which previously left controls stuck after a pause).
        // The notification is dismissible (setOngoing not set) and STOP fully exits.
        startForeground(NOTIF_ID, n);
        foregroundStarted = true;
        PlaybackWidget.update(this, snapshot, art, accentColor, false);
        if (lyricon != null) lyricon.push();
        OverlayLyricWindow.tick(c);
    }

    private void destroyLyricon() {
        LyriconBridge bridge = lyricon;
        lyricon = null;
        if (bridge != null) bridge.destroy();
    }

    private Notification buildNotification(PlaybackSnapshot.TrackMetadata t, boolean playing,
                                           Bitmap art, int accentColor) {
        Intent open = new Intent(this, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int pf = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent contentPi = PendingIntent.getActivity(this, 0, open, pf);

        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(t != null ? nz(t.title()) : "QPlayer")
                .setContentText(t != null ? nz(t.artist()) : "")
                .setContentIntent(contentPi)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                // CATEGORY_TRANSPORT + an ongoing notification while playing is how OEM
                // "live media" surfaces (ColorOS 流体云 media capsule, MIUI/HyperOS, etc.)
                // recognise this as an active session to elevate. Paused -> not ongoing so
                // the notification stays swipe-dismissible (and STOP fully exits).
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setOngoing(playing)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setColor(accentColor)
                .setColorized(true);
        if (art != null) b.setLargeIcon(art);

        b.addAction(new NotificationCompat.Action(android.R.drawable.ic_media_previous, I18n.tr("overlay.controls.prev"),
                MediaButtonReceiver.buildMediaButtonPendingIntent(this,
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS)));
        b.addAction(new NotificationCompat.Action(
                playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                I18n.tr(playing ? "notif.pause" : "notif.play"),
                MediaButtonReceiver.buildMediaButtonPendingIntent(this,
                        PlaybackStateCompat.ACTION_PLAY_PAUSE)));
        b.addAction(new NotificationCompat.Action(android.R.drawable.ic_media_next, I18n.tr("overlay.controls.next"),
                MediaButtonReceiver.buildMediaButtonPendingIntent(this,
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT)));
        if (t != null && t.likeable()) {
            b.addAction(new NotificationCompat.Action(favoriteIcon(t), favoriteLabel(t), favoriteIntent(t)));
        }
        if (OverlayLyricWindow.isWanted()) {
            boolean locked = OverlayLyricWindow.isLocked();
            b.addAction(new NotificationCompat.Action(
                    locked ? R.drawable.ic_overlay_unlock : R.drawable.ic_overlay_lock,
                    I18n.tr(locked ? "notif.overlayLyric.unlock" : "notif.overlayLyric.lock"),
                    overlayLockIntent()));
        }

        androidx.media.app.NotificationCompat.MediaStyle style =
                new androidx.media.app.NotificationCompat.MediaStyle()
                        .setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2)
                        .setShowCancelButton(true)
                        .setCancelButtonIntent(MediaButtonReceiver.buildMediaButtonPendingIntent(this,
                                PlaybackStateCompat.ACTION_STOP));
        b.setStyle(style);
        return b.build();
    }

    private static String favoriteLabel(PlaybackSnapshot.TrackMetadata track) {
        return I18n.tr(track.liked() ? "notif.unlike" : "notif.like");
    }

    private static int favoriteIcon(PlaybackSnapshot.TrackMetadata track) {
        return track.liked() ? R.drawable.ic_widget_heart_filled : R.drawable.ic_widget_heart_outline;
    }

    private static Bundle favoriteExtras(PlaybackSnapshot.TrackMetadata track) {
        Bundle extras = new Bundle();
        extras.putString(FAVORITE_MEDIA_ID, track.canonicalId());
        extras.putBoolean(FAVORITE_WAS_LIKED, track.liked());
        return extras;
    }

    private PendingIntent favoriteIntent(PlaybackSnapshot.TrackMetadata track) {
        Intent toggle = new Intent(this, PlaybackService.class)
                .setAction(CUSTOM_FAVORITE)
                .setData(new Uri.Builder().scheme("qplayer").authority("favorite")
                        .appendPath(track.canonicalId()).build())
                .putExtras(favoriteExtras(track));
        // PendingIntent equality ignores extras, so key it by both track and the displayed state.
        return PendingIntent.getService(this, track.liked() ? 4 : 3, toggle, PendingIntent.FLAG_IMMUTABLE);
    }

    private PendingIntent overlayLockIntent() {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        Intent toggle = new Intent(this, PlaybackService.class).setAction(ACTION_TOGGLE_OVERLAY_LOCK);
        return PendingIntent.getService(this, 2, toggle, flags);
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Playback",
                NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.createNotificationChannel(ch);
    }

    /** Decoded off the main thread straight from the snapshot's immutable bytes. */
    private Bitmap notificationArtwork(PlaybackSnapshot.Artwork version) {
        int size = Math.min(512, Math.max(128,
                Math.round(192f * getResources().getDisplayMetrics().density)));
        if (artworkVersion == version && artworkSize == size) return artwork;
        artworkVersion = version;
        artworkSize = size;
        artwork = null;
        long generation = ++artworkGeneration;
        if (version == null || checkpointWorker == null) return null;
        checkpointWorker.execute(() -> {
            Bitmap decoded = decode(version, size);
            main.post(() -> {
                if (stopping || instance != this || artworkGeneration != generation) return;
                artwork = decoded;
                onControllerChanged();
            });
        });
        return null;
    }

    private static Bitmap decode(PlaybackSnapshot.Artwork artwork, int size) {
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(artwork.openStream(), null, options);
            options.inSampleSize = 1;
            while (options.outWidth / options.inSampleSize > size * 2
                    || options.outHeight / options.inSampleSize > size * 2) {
                options.inSampleSize *= 2;
            }
            options.inJustDecodeBounds = false;
            Bitmap decoded = BitmapFactory.decodeStream(artwork.openStream(), null, options);
            if (decoded == null || (decoded.getWidth() <= size && decoded.getHeight() <= size)) {
                return decoded;
            }
            float scale = size / (float) Math.max(decoded.getWidth(), decoded.getHeight());
            Bitmap scaled = Bitmap.createScaledBitmap(decoded,
                    Math.max(1, Math.round(decoded.getWidth() * scale)),
                    Math.max(1, Math.round(decoded.getHeight() * scale)), true);
            if (scaled != decoded) decoded.recycle();
            return scaled;
        } catch (RuntimeException error) {
            Logger.warn("notification artwork decode failed: {}", error.toString());
            return null;
        }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /** Parse a #RRGGBB hex string to an int color (A=FF). Returns 0 on failure. */
    private static int parseHexColor(String hex) {
        if (hex == null || hex.length() != 7 || hex.charAt(0) != '#') return 0;
        try {
            return 0xFF000000 | Integer.parseInt(hex.substring(1), 16);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
