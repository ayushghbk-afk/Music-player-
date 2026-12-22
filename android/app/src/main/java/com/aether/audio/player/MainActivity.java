package com.aether.audio.player;

import android.content.ComponentCallbacks2;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.Window;
import android.webkit.WebSettings;

import com.aether.audio.player.playback.MusicPlayerPlugin;
import com.getcapacitor.BridgeActivity;

@androidx.media3.common.util.UnstableApi
public class MainActivity extends BridgeActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        registerPlugin(MusicPlayerPlugin.class);
        super.onCreate(savedInstanceState);

        Window window = getWindow();
        window.setStatusBarColor(Color.parseColor("#050505"));
        window.setNavigationBarColor(Color.parseColor("#050505"));

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            window.getDecorView().setSystemUiVisibility(0);
        }

        if (bridge != null && bridge.getWebView() != null) {
            WebSettings settings = bridge.getWebView().getSettings();
            settings.setDomStorageEnabled(true);
            settings.setDatabaseEnabled(true);
            settings.setAllowFileAccess(true);
            settings.setAllowContentAccess(true);
            settings.setMediaPlaybackRequiresUserGesture(false);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            }
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE &&
                bridge != null && bridge.getWebView() != null) {
            try {
                // Drop only the WebView's RAM cache. Native ExoPlayer playback
                // and its foreground notification are deliberately left running.
                bridge.getWebView().clearCache(false);
            } catch (Exception ignored) {
                // Memory cleanup is best-effort and must not crash playback.
            }
        }
    }
}
