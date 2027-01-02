package dev.nop.hongguolsp;

import android.app.Activity;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface;

/** Bridge to the verified portrait and landscape episode adapters. */
final class EpisodePlayback {
    private static final Set<Class<?>> INSTALLED =
            Collections.newSetFromMap(new WeakHashMap<Class<?>, Boolean>());
    // A pager can be bound and already playing before Activity.onResume, including on rotation.
    private static final Map<View, WeakReference<Object>> ADAPTER_INSTANCES = new WeakHashMap<>();
    private static boolean loggedFailure;

    private static final XposedInterface.Hooker REFRESH = Hooks.after(chain -> {
        if (ModuleSettings.isHidePlayerControlsEnabled()) {
            PlayerControlsController.onPlaybackChanged();
        }
    });

    private EpisodePlayback() {
    }

    static synchronized void install(ClassLoader loader) {
        BackgroundAutoNext.install(loader);
        for (PlaybackHost.Profile profile : PlaybackHost.available(loader)) {
            for (Class<?> adapter : profile.adapters(loader)) {
                installAdapter(adapter, profile);
            }
            Class<?> player = HostReflection.findClassIfExists(profile.playerClass, loader);
            installPlayer(player, profile);
        }
    }

    private static void installPlayer(Class<?> player, PlaybackHost.Profile profile) {
        if (player != null && INSTALLED.add(player)) {
            // The state callback dispatches play, pause and stop for both normal and shared players.
            Hooks.all(player, profile.state, "playback", Hooks.after(chain -> {
                if (chain.getArgs().size() == 2 && chain.getArg(0) instanceof Integer) {
                    ScreenOffPlayback.onPlayerState(chain.getThisObject(),
                            (Integer) chain.getArg(0));
                }
                if (ModuleSettings.isHidePlayerControlsEnabled()) {
                    PlayerControlsController.onPlaybackChanged();
                }
            }));
        }
    }

    private static void installAdapter(Class<?> adapter, PlaybackHost.Profile profile) {
        if (adapter != null && INSTALLED.add(adapter)) {
            EpisodeAdFilter.install(adapter, profile);
            Hooks.constructors(adapter, "playback", Hooks.after(chain -> {
                if (!chain.getArgs().isEmpty() && chain.getArg(0) instanceof View) {
                    synchronized (ADAPTER_INSTANCES) {
                        ADAPTER_INSTANCES.put((View) chain.getArg(0),
                                new WeakReference<>(chain.getThisObject()));
                    }
                }
            }));
            Hooks.all(adapter, profile.selected, "playback", REFRESH);
            // The host invokes this toggle after its gesture and
            // popup checks. Reveal before it updates the pause UI. Leave dispatch,
            // playback and the return value entirely under the host's control.
            Hooks.all(adapter, profile.toggle, "playback", Hooks.before(chain -> {
                if (ModuleSettings.isHidePlayerControlsEnabled()
                        && Looper.myLooper() == Looper.getMainLooper()) {
                    PlayerControlsController.onManualToggle(chain.getThisObject());
                }
            }));
        }
    }

    static Object visibleAdapter(View content) {
        Object selected = null;
        int largestArea = 0;
        Rect visible = new Rect();
        synchronized (ADAPTER_INSTANCES) {
            for (Map.Entry<View, WeakReference<Object>> entry : ADAPTER_INSTANCES.entrySet()) {
                View pager = entry.getKey();
                Object adapter = entry.getValue().get();
                if (adapter == null || pager == null || !pager.isShown()
                        || pager.getRootView() != content.getRootView()) {
                    continue;
                }
                try {
                    // A pager also contains preloaded neighbours. Only the selected holder
                    // can start a countdown, including during a portrait/landscape handoff.
                    Object holder = HostReflection.callMethod(adapter, PlaybackHost.adapter(adapter).holder);
                    if (holder == null) {
                        continue;
                    }
                    View page = (View) HostReflection.getObjectField(holder, "itemView");
                    if (page == null || !page.isShown() || page.getRootView() != content.getRootView()
                            || !page.getGlobalVisibleRect(visible)
                            || page.findViewWithTag("VIDEO_VIEW_TAG") == null) {
                        continue;
                    }
                    int area = visible.width() * visible.height();
                    if (area > largestArea) {
                        selected = adapter;
                        largestArea = area;
                    }
                } catch (Throwable error) {
                    logFailure(error);
                }
            }
        }
        return selected;
    }

    static List<Object> diagnosticAdapters(Activity activity) {
        return adapters(activity, true);
    }

    private static List<Object> adapters(Activity activity, boolean requireAttached) {
        List<Object> found = new ArrayList<>();
        if (activity == null || activity.getWindow() == null) {
            return found;
        }
        synchronized (ADAPTER_INSTANCES) {
            for (Map.Entry<View, WeakReference<Object>> entry : ADAPTER_INSTANCES.entrySet()) {
                Object adapter = entry.getValue().get();
                View pager = entry.getKey();
                if (adapter != null && pager != null && (!requireAttached || pager.isAttachedToWindow())
                        && pager.getRootView() == activity.getWindow().getDecorView()) {
                    found.add(adapter);
                }
            }
        }
        return found;
    }

    // Do not create the lazy player handler when checking a stopped or preloaded page.
    static Object initializedPlayer(Object adapter) {
        try {
            Object lazy = HostReflection.getObjectField(adapter, PlaybackHost.adapter(adapter).lazy);
            if (lazy != null && Boolean.TRUE.equals(HostReflection.callMethod(lazy, "isInitialized"))) {
                return HostReflection.getObjectField(HostReflection.callMethod(lazy, "getValue"), "f");
            }
        } catch (Throwable ignored) {
            // Unsupported adapter or already unbound.
        }
        return null;
    }

    static String playingVideoId(Object adapter) {
        if (adapter == null) {
            return null;
        }
        try {
            // The getter returns PlayerHandlerExt.f (current), never its next/prepared player g.
            PlaybackHost.Profile profile = PlaybackHost.adapter(adapter);
            Object player = HostReflection.callMethod(adapter, profile.currentPlayer);
            if (player == null || !Boolean.TRUE.equals(HostReflection.callMethod(player, "isPlaying"))) {
                return null;
            }
            String videoId = (String) HostReflection.callMethod(player, profile.playerVideoId);
            int position = HostReflection.getIntField(adapter, profile.position);
            return videoId != null && !videoId.isEmpty()
                    && videoId.equals(HostReflection.callMethod(adapter, profile.videoId, position))
                    ? videoId : null;
        } catch (Throwable error) {
            logFailure(error);
            return null;
        }
    }

    static boolean isSelectedPlayer(Activity owner, Object candidate, boolean requireAttached) {
        if (owner == null || candidate == null) {
            return false;
        }
        int matching = 0;
        boolean candidateSelected = false;
        for (Object adapter : adapters(owner, requireAttached)) {
            PlaybackHost.Profile profile = PlaybackHost.adapter(adapter);
            Object player = initializedPlayer(adapter);
            if (player == null) {
                continue;
            }
            int position = HostReflection.getIntField(adapter, profile.position);
            if (position < 0) {
                continue;
            }
            Object pager = HostReflection.getObjectField(adapter, "k");
            if (AudioFocusPolicy.matchesEpisode(ModuleSettings.isBackgroundPlaybackEnabled(),
                    true, position, (Integer) HostReflection.callMethod(pager, "getCurrentItem"),
                    (String) HostReflection.callMethod(adapter, profile.videoId, position),
                    (String) HostReflection.callMethod(player, profile.playerVideoId),
                    Boolean.TRUE.equals(HostReflection.callMethod(player, profile.shared)))) {
                matching++;
                candidateSelected |= player == candidate;
            }
        }
        // Rotation or two attached pagers must not broaden the focus policy.
        return matching == 1 && candidateSelected;
    }

    private static void logFailure(Throwable error) {
        if (!loggedFailure) {
            loggedFailure = true;
            Hooks.log("[NoP] episode controls unavailable: " + error);
        }
    }
}
