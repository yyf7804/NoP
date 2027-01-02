package dev.nop.hongguolsp;

import android.app.Activity;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Looper;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface.Chain;

/** Opts the selected episode out of system ducking during the host's own focus request. */
final class EpisodeAudioFocus {
    private static final Set<Class<?>> HOOKED =
            Collections.newSetFromMap(new WeakHashMap<Class<?>, Boolean>());
    private static final ThreadLocal<Object> REQUESTING = new ThreadLocal<>();
    private static final ThreadLocal<Activity> STARTING = new ThreadLocal<>();
    private static boolean managerHooked;
    private static boolean loggedFailure;

    private EpisodeAudioFocus() {
    }

    static synchronized void install(ClassLoader loader) {
        for (PlaybackHost.Profile profile : PlaybackHost.available(loader)) {
            install(profile, loader);
        }
    }

    private static void install(PlaybackHost.Profile profile, ClassLoader loader) {
        Class<?> player = HostReflection.findClassIfExists(profile.playerClass, loader);
        if (player == null || HOOKED.contains(player)) {
            return;
        }
        if (!managerHooked) {
            try {
                Hooks.hook(AudioManager.class.getDeclaredMethod("requestAudioFocus",
                        AudioFocusRequest.class), "episode-audio-focus", chain -> {
                    Object[] arguments = null;
                    Object requesting = requestingPlayer();
                    if (requesting == null || !ModuleSettings.isBackgroundPlaybackEnabled()) {
                        return chain.proceed();
                    }
                    try {
                        AudioFocusRequest original = (AudioFocusRequest) chain.getArg(0);
                        PlaybackHost.Profile requestingProfile = PlaybackHost.player(requesting);
                        Object helper = HostReflection.getObjectField(requesting,
                                requestingProfile.focusHelper);
                        // Both verified helpers retain owner a and cached request c.
                        boolean ownsRequest = helper != null
                                && requestingProfile.focusHelperClass.equals(helper.getClass().getName())
                                && HostReflection.getObjectField(helper, "a") == requesting
                                && HostReflection.getObjectField(helper, "c") == original;
                        AudioAttributes attributes = original.getAudioAttributes();
                        if (AudioFocusPolicy.shouldPreventDucking(ownsRequest,
                                helper == null ? null : helper.getClass().getName(),
                                original.getFocusGain(), attributes.getUsage(),
                                attributes.getContentType()) && !original.willPauseWhenDucked()) {
                            // Keep the listener, handler, attributes and all other request flags.
                            // The host ignores CAN_DUCK but still handles LOSS and LOSS_TRANSIENT.
                            // The same listener identity also preserves the host's abandon request.
                            AudioFocusRequest replacement = new AudioFocusRequest.Builder(original)
                                    .setWillPauseWhenDucked(true).build();
                            arguments = new Object[] {replacement};
                        }
                    } catch (RuntimeException | LinkageError error) {
                        report(error);
                    }
                    // Never retry the host request, including when it throws.
                    Object result = arguments == null ? chain.proceed() : chain.proceed(arguments);
                    if (arguments != null) {
                        DiagnosticLog.event("audio-focus", "episode no-duck request result=" + result
                                + " player=" + DiagnosticLog.identity(requesting));
                    }
                    return result;
                });
                managerHooked = true;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                report(error);
                return;
            }
        }
        int count = Hooks.all(player, profile.requestFocus, "episode-audio-focus", chain -> {
            Object current = null;
            try {
                // Focus is requested before playback starts. Match selection without requiring isPlaying.
                if (ModuleSettings.isBackgroundPlaybackEnabled()
                        && Looper.myLooper() == Looper.getMainLooper()) {
                    Activity starting = STARTING.get();
                    Activity owner = starting != null ? starting : HongguoLspModule.playbackEpisode();
                    if (owner != null && !owner.isFinishing() && !owner.isDestroyed()
                            && !owner.isChangingConfigurations()
                            && EpisodePlayback.isSelectedPlayer(owner, chain.getThisObject(),
                                    starting == null)) {
                        current = chain.getThisObject();
                    }
                }
            } catch (RuntimeException | LinkageError error) {
                report(error);
            }
            return withRequestScope(current, chain);
        });
        if (count > 0) {
            HOOKED.add(player);
        } else {
            report(new IllegalStateException("Episode audio focus entry missing"));
        }
    }

    static Object requestingPlayer() {
        return REQUESTING.get();
    }

    static Object withStartingEpisode(Activity activity, Chain chain) throws Throwable {
        Activity previous = STARTING.get();
        STARTING.set(HongguoLspModule.isEpisodeActivity(activity) ? activity : null);
        try {
            return chain.proceed();
        } finally {
            if (previous == null) {
                STARTING.remove();
            } else {
                STARTING.set(previous);
            }
        }
    }

    static Object withRequestScope(Object current, Chain chain) throws Throwable {
        Object previous = REQUESTING.get();
        // An unrelated nested request must not inherit an outer episode's scope.
        REQUESTING.set(current);
        try {
            return chain.proceed();
        } finally {
            if (previous == null) {
                REQUESTING.remove();
            } else {
                REQUESTING.set(previous);
            }
        }
    }

    private static void report(Throwable error) {
        if (!loggedFailure) {
            loggedFailure = true;
            Hooks.log("[NoP] episode audio focus unavailable: " + error);
            DiagnosticLog.event("audio-focus", "unavailable " + error.getClass().getName());
        }
    }
}
