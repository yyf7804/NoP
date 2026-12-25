package dev.nop.hongguolsp;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.lang.ref.WeakReference;
import java.util.concurrent.CopyOnWriteArrayList;

/** Settings owned by the hooked application's private storage. */
final class ModuleSettings {
    private static final String FILE_NAME = "nop_settings";
    private static final String BACKGROUND_PLAYBACK = "background_playback";
    private static final String HIDE_PLAYER_CONTROLS = "hide_player_controls";
    // Keep the existing preference so upgrading preserves the button's visibility.
    private static final String EPISODE_LOG_BUTTON = "diagnostic_log";
    private static final Object LOCK = new Object();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final CopyOnWriteArrayList<WeakReference<ChangeListener>> LISTENERS =
            new CopyOnWriteArrayList<>();
    private static volatile SharedPreferences preferences;
    private static volatile boolean backgroundPlaybackEnabled = true;
    private static volatile boolean hidePlayerControlsEnabled;
    private static volatile boolean episodeLogButtonEnabled = true;

    interface ChangeListener {
        void onSettingsChanged();
    }

    private static final SharedPreferences.OnSharedPreferenceChangeListener PREFERENCE_LISTENER =
            (sharedPreferences, key) -> {
                if (key == null || BACKGROUND_PLAYBACK.equals(key)
                        || HIDE_PLAYER_CONTROLS.equals(key) || EPISODE_LOG_BUTTON.equals(key)) {
                    readPreferences(sharedPreferences);
                }
            };

    private ModuleSettings() {
    }

    static void initialize(Context context) {
        if (context == null || preferences != null) {
            return;
        }
        Context applicationContext = context.getApplicationContext();
        if (applicationContext == null && context instanceof Application) {
            applicationContext = context;
        }
        // Never retain an Activity through its preferences when attach is not complete yet.
        if (applicationContext == null) {
            return;
        }
        synchronized (LOCK) {
            if (preferences != null) {
                return;
            }
            SharedPreferences loaded = applicationContext.getSharedPreferences(
                    FILE_NAME, Context.MODE_PRIVATE);
            backgroundPlaybackEnabled = loaded.getBoolean(BACKGROUND_PLAYBACK, true);
            hidePlayerControlsEnabled = loaded.getBoolean(HIDE_PLAYER_CONTROLS, false);
            episodeLogButtonEnabled = loaded.getBoolean(EPISODE_LOG_BUTTON, true);
            loaded.registerOnSharedPreferenceChangeListener(PREFERENCE_LISTENER);
            preferences = loaded;
        }
        notifyChanged();
    }

    static boolean isBackgroundPlaybackEnabled() {
        return backgroundPlaybackEnabled;
    }

    static boolean isHidePlayerControlsEnabled() {
        return hidePlayerControlsEnabled;
    }

    static void setBackgroundPlaybackEnabled(boolean enabled) {
        setBoolean(BACKGROUND_PLAYBACK, enabled);
    }

    static void setHidePlayerControlsEnabled(boolean enabled) {
        setBoolean(HIDE_PLAYER_CONTROLS, enabled);
    }

    static boolean isEpisodeLogButtonEnabled() {
        return episodeLogButtonEnabled;
    }

    static void setEpisodeLogButtonEnabled(boolean enabled) {
        setBoolean(EPISODE_LOG_BUTTON, enabled);
    }

    static void addChangeListener(ChangeListener listener) {
        if (listener == null) {
            return;
        }
        removeChangeListener(listener);
        LISTENERS.add(new WeakReference<>(listener));
    }

    static void removeChangeListener(ChangeListener listener) {
        for (WeakReference<ChangeListener> reference : LISTENERS) {
            ChangeListener existing = reference.get();
            if (existing == null || existing == listener) {
                LISTENERS.remove(reference);
            }
        }
    }

    private static void setBoolean(String key, boolean enabled) {
        boolean changed;
        synchronized (LOCK) {
            SharedPreferences loaded = preferences;
            if (loaded == null) {
                return;
            }
            if (BACKGROUND_PLAYBACK.equals(key)) {
                changed = backgroundPlaybackEnabled != enabled;
                backgroundPlaybackEnabled = enabled;
            } else if (HIDE_PLAYER_CONTROLS.equals(key)) {
                changed = hidePlayerControlsEnabled != enabled;
                hidePlayerControlsEnabled = enabled;
            } else if (EPISODE_LOG_BUTTON.equals(key)) {
                changed = episodeLogButtonEnabled != enabled;
                episodeLogButtonEnabled = enabled;
            } else {
                return;
            }
            if (changed) {
                // apply updates the in-memory value synchronously, then persists off the UI thread.
                loaded.edit().putBoolean(key, enabled).apply();
            }
        }
        if (changed) {
            notifyChanged();
        }
    }

    private static void readPreferences(SharedPreferences loaded) {
        boolean changed;
        synchronized (LOCK) {
            boolean background = loaded.getBoolean(BACKGROUND_PLAYBACK, true);
            boolean hide = loaded.getBoolean(HIDE_PLAYER_CONTROLS, false);
            boolean logButton = loaded.getBoolean(EPISODE_LOG_BUTTON, true);
            changed = background != backgroundPlaybackEnabled || hide != hidePlayerControlsEnabled
                    || logButton != episodeLogButtonEnabled;
            backgroundPlaybackEnabled = background;
            hidePlayerControlsEnabled = hide;
            episodeLogButtonEnabled = logButton;
        }
        if (changed) {
            notifyChanged();
        }
    }

    private static void notifyChanged() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(ModuleSettings::notifyChanged);
            return;
        }
        for (WeakReference<ChangeListener> reference : LISTENERS) {
            ChangeListener listener = reference.get();
            if (listener == null) {
                LISTENERS.remove(reference);
            } else {
                listener.onSettingsChanged();
            }
        }
    }
}
