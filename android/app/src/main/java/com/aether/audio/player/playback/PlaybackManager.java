package com.aether.audio.player.playback;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.audio.DefaultAudioSink;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;

/**
 * Owns the one native ExoPlayer used by Compose and the media-session service.
 *
 * There is no WebView or bridge in this class. Playback commands are released
 * only after MusicPlayerService has created its MediaSession, which keeps the
 * foreground-service lifecycle and notification controls in sync with ExoPlayer.
 */
@androidx.media3.common.util.UnstableApi
public final class PlaybackManager {
    public interface Listener {
        void onError(String message);
    }

    private static final long SERVICE_START_TIMEOUT_MS = 5000;
    private static final Object CREATE_LOCK = new Object();

    private static volatile PlaybackManager instance;

    private final Context appContext;
    private final ExoPlayer exoPlayer;
    private final Player player;
    private final AetherDspProcessor dsp = new AetherDspProcessor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<>();
    private final List<Runnable> pendingCommands = new ArrayList<>();

    private volatile boolean serviceReady;
    private boolean serviceStartScheduled;
    private volatile long playRequest;
    private volatile boolean switching;
    private float targetVolume = 1f;

    private final Runnable serviceTimeout = new Runnable() {
        @Override
        public void run() {
            failPendingCommands("Playback service did not start; try again with the app open");
        }
    };

    private PlaybackManager(Context context) {
        appContext = context.getApplicationContext();

        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build();

        ActivityManager activityManager =
                (ActivityManager) appContext.getSystemService(Context.ACTIVITY_SERVICE);
        boolean lowRam = activityManager != null
                && (activityManager.isLowRamDevice() || activityManager.getMemoryClass() <= 128);

        // Bound decoded-audio retention on memory-limited devices. These are
        // native Media3 buffers, not a WebView cache or a JavaScript audio graph.
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                        lowRam ? 1000 : 5000,
                        lowRam ? 3000 : 10000,
                        lowRam ? 500 : 2500,
                        lowRam ? 1000 : 5000)
                .setTargetBufferBytes(lowRam ? 1024 * 1024 : 4 * 1024 * 1024)
                .setBackBuffer(0, false)
                .build();
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(appContext) {
            @Override
            protected DefaultAudioSink buildAudioSink(Context context, boolean floatOutput,
                                                       boolean playbackParams) {
                return new DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(false)
                        .setAudioProcessors(new AudioProcessor[]{dsp})
                        .build();
            }
        };
        exoPlayer = new ExoPlayer.Builder(appContext, renderers)
                .setLooper(Looper.getMainLooper())
                .setLoadControl(loadControl)
                .build();
        exoPlayer.setAudioAttributes(attrs, true);
        exoPlayer.setHandleAudioBecomingNoisy(true);
        exoPlayer.setWakeMode(C.WAKE_MODE_NETWORK);
        player = exoPlayer;
        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(androidx.media3.common.PlaybackException error) {
                notifyError(error.getMessage() == null ? "Playback error" : error.getMessage());
            }
        });
    }

    public static PlaybackManager get(Context context) {
        if (instance != null) return instance;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            synchronized (CREATE_LOCK) {
                if (instance == null) {
                    instance = new PlaybackManager(context.getApplicationContext());
                }
                return instance;
            }
        }

        // All normal callers are on main. This fallback also makes service and
        // notification initialization safe if Android invokes us off-main.
        final CountDownLatch latch = new CountDownLatch(1);
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                get(context);
            } finally {
                latch.countDown();
            }
        });
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while initializing PlaybackManager", e);
        }
        synchronized (CREATE_LOCK) {
            if (instance == null) {
                throw new IllegalStateException("PlaybackManager failed to initialize");
            }
            return instance;
        }
    }

    public Player getPlayer() {
        return player;
    }

    public AetherDspProcessor.Meter getMeter() {
        return dsp.getMeter();
    }

    public void addListener(Listener listener) {
        synchronized (listeners) {
            if (!listeners.contains(listener)) listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        synchronized (listeners) {
            listeners.remove(listener);
        }
    }

    private void notifyError(String message) {
        List<Listener> current;
        synchronized (listeners) {
            current = new ArrayList<>(listeners);
        }
        for (Listener listener : current) listener.onError(message);
    }

    /** Called by MusicPlayerService after its MediaSession has been built. */
    public void onServiceReady() {
        runOnMain(() -> {
            if (serviceReady) return;
            serviceReady = true;
            serviceStartScheduled = false;
            mainHandler.removeCallbacks(serviceTimeout);
            drainPendingCommands();
        });
    }

    /** Called by MusicPlayerService when its session lifecycle ends. */
    public void onServiceDestroyed() {
        runOnMain(() -> {
            serviceReady = false;
            serviceStartScheduled = false;
            mainHandler.removeCallbacks(serviceTimeout);
        });
    }

    private void runWhenServiceReady(Runnable command) {
        runOnMain(() -> {
            if (serviceReady) {
                command.run();
                return;
            }
            synchronized (pendingCommands) {
                pendingCommands.add(command);
            }
            if (serviceStartScheduled) return;
            serviceStartScheduled = true;
            try {
                Intent intent = new Intent(appContext, MusicPlayerService.class);
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    appContext.startForegroundService(intent);
                } else {
                    appContext.startService(intent);
                }
            } catch (IllegalStateException | SecurityException e) {
                serviceStartScheduled = false;
                failPendingCommands("Android blocked the playback service: " + e.getMessage());
                return;
            }
            mainHandler.removeCallbacks(serviceTimeout);
            mainHandler.postDelayed(serviceTimeout, SERVICE_START_TIMEOUT_MS);
        });
    }

    private void drainPendingCommands() {
        List<Runnable> commands;
        synchronized (pendingCommands) {
            if (pendingCommands.isEmpty()) return;
            commands = new ArrayList<>(pendingCommands);
            pendingCommands.clear();
        }
        for (Runnable command : commands) command.run();
    }

    private void failPendingCommands(String message) {
        synchronized (pendingCommands) {
            pendingCommands.clear();
        }
        serviceStartScheduled = false;
        mainHandler.removeCallbacks(serviceTimeout);
        notifyError(message);
    }

    private void runOnMain(Runnable command) {
        if (Looper.myLooper() == Looper.getMainLooper()) command.run();
        else mainHandler.post(command);
    }

    /** Starts a native queue and begins at the requested track. */
    public void playQueue(final List<MediaItem> items, final int startIndex,
                          final long startPositionMs) {
        if (items == null || items.isEmpty()) return;
        final List<MediaItem> queue = new ArrayList<>(items);
        final int index = Math.max(0, Math.min(startIndex, queue.size() - 1));
        final long request = ++playRequest;
        runWhenServiceReady(() -> {
            if (request != playRequest) return;
            switching = true;
            try {
                player.setMediaItems(queue, index, Math.max(0, startPositionMs));
                player.prepare();
                player.play();
                player.setVolume(targetVolume);
            } catch (RuntimeException e) {
                notifyError("Unable to start playback: " + e.getMessage());
            } finally {
                switching = false;
            }
        });
    }

    public void playUri(final Uri uri, final String title, final String artist,
                        final String album, final long startPositionMs, final String trackId) {
        MediaMetadata metadata = new MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .build();
        MediaItem item = new MediaItem.Builder()
                .setMediaId(trackId == null || trackId.isEmpty() ? uri.toString() : trackId)
                .setUri(uri)
                .setMediaMetadata(metadata)
                .build();
        playQueue(Collections.singletonList(item), 0, startPositionMs);
    }

    public void play() {
        runWhenServiceReady(() -> {
            if (player.getMediaItemCount() == 0) return;
            if (player.getPlaybackState() == Player.STATE_IDLE) player.prepare();
            player.play();
        });
    }

    public void pause() {
        ++playRequest;
        switching = false;
        synchronized (pendingCommands) {
            pendingCommands.clear();
        }
        runOnMain(() -> {
            player.setVolume(targetVolume);
            player.pause();
        });
    }

    public void stop() {
        ++playRequest;
        switching = false;
        synchronized (pendingCommands) {
            pendingCommands.clear();
        }
        runOnMain(() -> {
            player.stop();
            player.clearMediaItems();
        });
    }

    public void seek(long positionMs) {
        runOnMain(() -> player.seekTo(Math.max(0, positionMs)));
    }

    public void setVolume(float volume) {
        targetVolume = Math.max(0f, Math.min(1f, volume));
        runOnMain(() -> {
            if (!switching) player.setVolume(targetVolume);
        });
    }

    public float getVolume() {
        return player.getVolume();
    }

    public void setPlaybackRate(float rate) {
        final float bounded = Math.max(0.5f, Math.min(3f, rate));
        runOnMain(() -> player.setPlaybackSpeed(bounded));
    }

    public float getPlaybackRate() {
        return player.getPlaybackParameters().speed;
    }

    public void setPauseAtEndOfMediaItems(boolean pauseAtEnd) {
        runOnMain(() -> exoPlayer.setPauseAtEndOfMediaItems(pauseAtEnd));
    }

    public boolean isPlaying() {
        return player.isPlaying();
    }

    public long getPositionMs() {
        return Math.max(0, player.getCurrentPosition());
    }

    public long getDurationMs() {
        long duration = player.getDuration();
        return duration == C.TIME_UNSET ? 0 : Math.max(0, duration);
    }

    /** Applies the same native ten-band/shelving/stereo/rack processor used by playback. */
    public void applyEQ(boolean enabled, double[] bands, double preamp, double bass,
                        double treble, double width, boolean headroom, boolean protection,
                        double balance, boolean mono, StudioRack rack) {
        dsp.update(enabled, bands, preamp, bass, treble, width, headroom, protection,
                balance, mono, rack);
    }
}
