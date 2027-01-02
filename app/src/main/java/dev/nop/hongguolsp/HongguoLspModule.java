package dev.nop.hongguolsp;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.ComponentCallbacks2;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedInterface.Hooker;
import io.github.libxposed.api.XposedModule;

public final class HongguoLspModule extends XposedModule {
    private String processName;
    private boolean installed;
    private static final String TARGET_PACKAGE = "com.phoenix.read";
    private static final String TAG = "[NoP] ";

    private static final Object LIFECYCLE_LOCK = new Object();
    private static final Set<Activity> RESUMED_ACTIVITIES =
            Collections.newSetFromMap(new WeakHashMap<Activity, Boolean>());
    private static volatile boolean userLeavingApp;
    private static volatile boolean appUiHidden;
    private static WeakReference<Activity> lastPausedActivity = new WeakReference<>(null);
    private static final Map<Class<?>, Set<String>> INSTALLED_PLAYER_HOOKS = new HashMap<>();
    private static final Set<String> LOGGED_INTERCEPTIONS =
            Collections.synchronizedSet(new HashSet<String>());

    private static final String[][] PLAYBACK_METHODS = {
            {"com.ss.ttvideoengine.TTVideoEngine", "pause"},
            {"com.ss.ttvideoengine.TTVideoEngine", "stop"},
            {"com.ss.ttvideoengine.MediaPlayerWrapper", "pause"},
            {"com.ss.ttvideoengine.MediaPlayerWrapper", "stop"},
            {"com.ss.videoarch.liveplayer.VideoLiveManager", "pause"},
            {"com.ss.videoarch.liveplayer.VideoLiveManager", "stop"}
    };

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        String process = param.getProcessName();
        if (!param.isSystemServer() && acceptsProcess(process)) {
            processName = process;
        }
    }

    static boolean acceptsProcess(String process) {
        return TARGET_PACKAGE.equals(process)
                || (process != null && process.startsWith(TARGET_PACKAGE + ":"));
    }

    @Override
    public synchronized void onPackageReady(PackageReadyParam param) {
        if (installed || !acceptsProcess(processName) || !TARGET_PACKAGE.equals(param.getPackageName())) {
            return;
        }
        installed = true;
        Hooks.bind(this);
        installHostHooks(param.getClassLoader());
        hookActivityLifecycle();
        hookApplicationBackgroundSignal();
        hookAdViews();
        Hooks.all(Application.class, "attach", "application", Hooks.after(chain -> {
            Application application = (Application) chain.getThisObject();
            if (!TARGET_PACKAGE.equals(application.getPackageName())) {
                return;
            }
            ModuleSettings.initialize(application);
            if (TARGET_PACKAGE.equals(processName)) {
                PlaybackForeground.install(application);
                ScreenOffPlayback.install(application);
            }
            // Host components may be loaded by a different loader after attach.
            installHostHooks(application.getClassLoader());
        }));
        Hooks.log(TAG + "API " + getApiVersion() + " hooks installed for " + processName);
    }

    private void installHostHooks(ClassLoader loader) {
        DiagnosticLog.install(loader, processName);
        hookPlaybackStops(loader);
        NoPMenuEntry.install(loader);
        PlayerControlsController.install(loader);
        EpisodeAudioFocus.install(loader);
    }

    private static void hookActivityLifecycle() {
        // A bound episode can start in onCreate/onStart before the first onResume.
        Hooker starting = chain -> EpisodeAudioFocus.withStartingEpisode(activityFrom(chain), chain);
        Hooks.all(Activity.class, "performCreate", "episode-audio-focus", starting);
        Hooks.all(Activity.class, "performStart", "episode-audio-focus", starting);
        Hooks.all(Instrumentation.class, "callActivityOnCreate", "episode-audio-focus", starting);
        Hooks.all(Instrumentation.class, "callActivityOnStart", "episode-audio-focus", starting);

        Hooker resume = chain -> {
            Activity activity = activityFrom(chain);
            if (activity == null) {
                return chain.proceed();
            }
            ModuleSettings.initialize(activity);
            synchronized (LIFECYCLE_LOCK) {
                RESUMED_ACTIVITIES.add(activity);
                lastPausedActivity = new WeakReference<>(null);
                userLeavingApp = false;
                appUiHidden = false;
            }
            PlaybackForeground.stop();
            BackgroundAutoNext.onForeground();
            Object result = chain.proceed();
            PlayerControlsController.onActivityResumed(activity);
            DiagnosticOverlay.onResumed(activity);
            return result;
        };

        Hooker pause = Hooks.before(chain -> {
            Activity activity = activityFrom(chain);
            if (activity != null) {
                synchronized (LIFECYCLE_LOCK) {
                    // A delayed stop from the previous page must not replace the
                    // current episode as its background owner.
                    if (!RESUMED_ACTIVITIES.remove(activity) && lastPausedActivity.get() != activity) {
                        return;
                    }
                    lastPausedActivity = new WeakReference<>(activity);
                }
                PlayerControlsController.onActivityPaused(activity);
                DiagnosticOverlay.onPaused(activity);
                ScreenOffPlayback.onPaused(activity);
            }
        });

        // Update background state before Activity overrides and AndroidX observers.
        Hooks.all(Activity.class, "performResume", "lifecycle", resume);
        Hooks.all(Activity.class, "performPause", "lifecycle", pause);
        Hooks.all(Activity.class, "performStop", "lifecycle", pause);
        Hooks.all(Instrumentation.class, "callActivityOnResume", "lifecycle", resume);
        Hooks.all(Instrumentation.class, "callActivityOnPause", "lifecycle", pause);
        Hooks.all(Activity.class, "performUserLeaving", "lifecycle",
                Hooks.before(chain -> userLeavingApp = true));
        Hooks.all(Activity.class, "performDestroy", "lifecycle", Hooks.before(chain -> {
            Activity activity = (Activity) chain.getThisObject();
            PlaybackForeground.onDestroyed(activity);
            BackgroundAutoNext.onDestroyed(activity);
            PlayerControlsController.onActivityDestroyed(activity);
            NoPSettingsPage.onActivityDestroyed(activity);
            DiagnosticOverlay.onDestroyed(activity);
            synchronized (LIFECYCLE_LOCK) {
                RESUMED_ACTIVITIES.remove(activity);
                if (lastPausedActivity.get() == activity) {
                    lastPausedActivity.clear();
                }
            }
        }));
    }

    private static Activity activityFrom(Chain chain) {
        if (chain.getThisObject() instanceof Activity activity) {
            return activity;
        }
        return !chain.getArgs().isEmpty() && chain.getArg(0) instanceof Activity activity
                ? activity : null;
    }

    private static void hookApplicationBackgroundSignal() {
        Hooks.all(Application.class, "onTrimMemory", "lifecycle", Hooks.before(chain -> {
            if (chain.getArg(0) instanceof Integer level && level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
                appUiHidden = true;
            }
        }));
    }

    private static void hookAdViews() {
        Hooks.all(ViewGroup.class, "addView", "ad-views", Hooks.before(chain -> {
            if (chain.getArg(0) instanceof View child) {
                hideIfAdView(child);
            }
        }));

        // Run before controls so they remember GONE for any hidden ad view.
        Hooks.all(View.class, "setVisibility", "ad-views", 100, chain -> {
            View view = (View) chain.getThisObject();
            if (!isAdView(view)) {
                return chain.proceed();
            }
            DiagnosticLog.adView(view, "NoP-ad-hide target=8", (Integer) chain.getArg(0));
            return chain.proceed(new Object[] {View.GONE});
        });
    }

    private static void hideIfAdView(View view) {
        if (isAdView(view)) {
            DiagnosticLog.adView(view, "NoP-ad-added-hidden", view.getVisibility());
            view.setVisibility(View.GONE);
        }
    }

    private static boolean isAdView(View view) {
        String className = view.getClass().getName();
        if (AdViewPolicy.isAdClassName(className)) {
            return true;
        }

        int viewId = view.getId();
        if (viewId == View.NO_ID) {
            return false;
        }
        try {
            String idName = view.getResources().getResourceEntryName(viewId).toLowerCase(Locale.ROOT);
            return idName.contains("banner")
                    || idName.contains("advert")
                    || idName.contains("promotion")
                    || "ad".equals(idName)
                    || idName.startsWith("ad_")
                    || idName.endsWith("_ad")
                    || idName.contains("_ad_");
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static synchronized void hookPlaybackStops(ClassLoader classLoader) {
        List<String[]> targets = new ArrayList<>();
        Collections.addAll(targets, PLAYBACK_METHODS);
        for (PlaybackHost.Profile profile : PlaybackHost.available(classLoader)) {
            for (Class<?> adapter : profile.adapters(classLoader)) {
                targets.add(new String[] {adapter.getName(), profile.pause});
            }
            targets.add(new String[] {profile.playerClass, "pause"});
            targets.add(new String[] {profile.playerClass, "stop"});
        }
        for (String[] target : targets) {
            Class<?> playerClass = HostReflection.findClassIfExists(target[0], classLoader);
            if (playerClass == null) {
                continue;
            }
            Set<String> installed = INSTALLED_PLAYER_HOOKS.get(playerClass);
            if (installed == null) {
                installed = new HashSet<>();
                INSTALLED_PLAYER_HOOKS.put(playerClass, installed);
            }
            if (!installed.add(target[1])) {
                continue;
            }
            String hookName = target[0] + "." + target[1];
            int count = Hooks.all(playerClass, target[1], "background", chain -> {
                if (!shouldKeepPlayingInBackground()) {
                    return chain.proceed();
                }
                DiagnosticLog.event("background-retain", hookName + DiagnosticLog.caller());
                if (LOGGED_INTERCEPTIONS.add(hookName)) {
                    Hooks.log(TAG + "kept background playback at " + hookName);
                }
                return null;
            });
            Hooks.log(TAG + hookName + ": " + count + " hook(s)");
        }
    }

    static Activity backgroundEpisode() {
        synchronized (LIFECYCLE_LOCK) {
            Activity paused = lastPausedActivity.get();
            if (!RESUMED_ACTIVITIES.isEmpty() || paused == null || paused.isFinishing()
                    || paused.isChangingConfigurations() || paused.isDestroyed()
                    || !EpisodePagePolicy.allowsBackgroundPlayback(
                            ModuleSettings.isBackgroundPlaybackEnabled(), isEpisodeActivity(paused))) {
                return null;
            }
            return paused;
        }
    }

    static Activity playbackEpisode() {
        synchronized (LIFECYCLE_LOCK) {
            if (!RESUMED_ACTIVITIES.isEmpty()) {
                if (RESUMED_ACTIVITIES.size() != 1) {
                    return null;
                }
                Activity current = RESUMED_ACTIVITIES.iterator().next();
                return ModuleSettings.isBackgroundPlaybackEnabled() && isEpisodeActivity(current)
                        && !current.isFinishing() && !current.isChangingConfigurations()
                        && !current.isDestroyed() ? current : null;
            }
        }
        return backgroundEpisode();
    }

    private static boolean shouldKeepPlayingInBackground() {
        Activity paused;
        boolean hasResumedActivity;
        synchronized (LIFECYCLE_LOCK) {
            hasResumedActivity = !RESUMED_ACTIVITIES.isEmpty();
            paused = lastPausedActivity.get();
        }
        if (!EpisodePagePolicy.allowsBackgroundPlayback(
                ModuleSettings.isBackgroundPlaybackEnabled(), isEpisodeActivity(paused))) {
            return false;
        }
        boolean ownerExiting = paused != null
                && (paused.isFinishing() || paused.isChangingConfigurations());
        boolean backgroundConfirmed = paused != null || userLeavingApp || appUiHidden;
        if (hasResumedActivity || !backgroundConfirmed || ownerExiting) {
            return false;
        }
        return BackgroundPlaybackPolicy.shouldKeepPlaying(hasResumedActivity, backgroundConfirmed,
                ownerExiting, Thread.currentThread().getStackTrace());
    }

    static boolean isEpisodeActivity(Activity activity) {
        if (activity == null) {
            return false;
        }
        for (Class<?> type = activity.getClass(); type != null; type = type.getSuperclass()) {
            if (EpisodePagePolicy.isEpisodeActivity(type.getName())) {
                return true;
            }
        }
        return false;
    }
}
