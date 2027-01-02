package dev.nop.hongguolsp;

import android.app.Activity;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

import java.lang.ref.WeakReference;

/** Main-thread background audio handling, with a bounded CPU lease only while the screen is off. */
final class ScreenOffPlayback {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable CHECK = ScreenOffPlayback::check;
    private static final Runnable RENEW = ScreenOffPlayback::scheduleCheck;
    private static final long TIMEOUT_MS = 60_000;
    private static final long RECHECK_MS = 45_000;
    private static PowerManager power;
    private static PowerManager.WakeLock cpu;
    private static WeakReference<Object> active = new WeakReference<>(null);
    private static boolean installed;

    private ScreenOffPlayback() {
    }

    static void install(Application application) {
        if (installed) {
            return;
        }
        try {
            power = (PowerManager) application.getSystemService(Context.POWER_SERVICE);
            // The screen can turn off after the user already left the app.
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                        release();
                        scheduleCheck();
                    } else if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                        scheduleCheck();
                    }
                }
            };
            if (Build.VERSION.SDK_INT >= 33) {
                application.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                application.registerReceiver(receiver, filter);
            }
            installed = true;
        } catch (RuntimeException error) {
            DiagnosticLog.event("screen-off", "receiver unavailable " + error.getClass().getName());
        }
    }

    static void onPaused(Activity activity) {
        if (HongguoLspModule.backgroundEpisode() == activity) {
            // The Activity is still visible inside onPause. Request a real media service
            // now, before background-start restrictions apply after the window disappears.
            PlaybackForeground.start(activity);
            scheduleCheck();
        }
    }

    static void onPlayerState(Object player, int state) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> onPlayerState(player, state));
            return;
        }
        PlaybackForeground.onPlayerState(player, state);
        if (state == 1) {
            if (HongguoLspModule.backgroundEpisode() != null) {
                scheduleCheck();
            }
        } else {
            releasePlayer(player);
        }
    }

    static void scheduleCheck() {
        MAIN.removeCallbacks(CHECK);
        MAIN.post(CHECK);
    }

    private static void check() {
        try {
            Activity owner = HongguoLspModule.backgroundEpisode();
            if (owner == null || power == null) {
                release();
                return;
            }
            if (!allowsAudioOnly(owner)) {
                // A paused picture-in-picture or split-screen window may still display video.
                BackgroundAutoNext.onForeground();
                return;
            }
            Object selectedAdapter = null;
            Object selectedPlayer = null;
            for (Object adapter : EpisodePlayback.diagnosticAdapters(owner)) {
                Object player = EpisodePlayback.initializedPlayer(adapter);
                if (player == null || !isCurrent(adapter, player)) {
                    continue;
                }
                if (selectedAdapter != null) {
                    // Rotation or two live pagers: do not guess which one owns audio.
                    release();
                    return;
                }
                selectedAdapter = adapter;
                selectedPlayer = player;
            }
            if (selectedPlayer == null || !BackgroundAutoNext.useBackgroundAudio(
                    owner, selectedAdapter, selectedPlayer)) {
                release();
                return;
            }
            if (!ScreenOffPolicy.shouldHoldCpu(HongguoLspModule.backgroundEpisode() == owner,
                    power.isInteractive(), isCurrent(selectedAdapter, selectedPlayer))) {
                releaseCpu();
                return;
            }
            if (cpu == null) {
                // Runs in the host, which declares WAKE_LOCK. Never light up the display.
                cpu = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NoP:EpisodeAudio");
                cpu.setReferenceCounted(false);
            }
            cpu.acquire(TIMEOUT_MS);
            if (active.get() != selectedPlayer) {
                active = new WeakReference<>(selectedPlayer);
                DiagnosticLog.event("screen-off", "cpu acquired " + DiagnosticLog.identity(selectedPlayer));
            }
            MAIN.removeCallbacks(RENEW);
            MAIN.postDelayed(RENEW, RECHECK_MS);
        } catch (Throwable error) {
            release();
            DiagnosticLog.event("screen-off", "unavailable " + error.getClass().getName());
        }
    }

    static boolean allowsAudioOnly(Activity owner) {
        return owner != null && power != null && ScreenOffPolicy.allowsAudioOnly(
                power.isInteractive(), owner.isInPictureInPictureMode(), owner.isInMultiWindowMode());
    }

    private static boolean isCurrent(Object adapter, Object player) {
        PlaybackHost.Profile profile = PlaybackHost.adapter(adapter);
        int selected = HostReflection.getIntField(adapter, profile.position);
        if (selected < 0) {
            return false;
        }
        Object pager = HostReflection.getObjectField(adapter, "k");
        return ScreenOffPolicy.matches(selected, (Integer) HostReflection.callMethod(pager, "getCurrentItem"),
                (String) HostReflection.callMethod(adapter, profile.videoId, selected),
                (String) HostReflection.callMethod(player, profile.playerVideoId),
                Boolean.TRUE.equals(HostReflection.callMethod(player, "isPlaying")),
                Boolean.TRUE.equals(HostReflection.callMethod(player, profile.shared)));
    }

    static boolean isPlayingEpisode(Activity owner) {
        if (owner == null || owner != HongguoLspModule.backgroundEpisode()) {
            return false;
        }
        try {
            int matching = 0;
            for (Object adapter : EpisodePlayback.diagnosticAdapters(owner)) {
                Object player = EpisodePlayback.initializedPlayer(adapter);
                if (player != null && isCurrent(adapter, player)) {
                    matching++;
                }
            }
            return matching == 1;
        } catch (RuntimeException error) {
            DiagnosticLog.event("background-service", "selection unavailable "
                    + error.getClass().getName());
            return false;
        }
    }

    static void releasePlayer(Object player) {
        if (active.get() == player) {
            // A newer player's start event may already have queued CHECK. Releasing the
            // old player must leave that immediate handoff check intact.
            releaseCpu();
        }
    }

    static void release() {
        MAIN.removeCallbacks(CHECK);
        releaseCpu();
    }

    private static void releaseCpu() {
        MAIN.removeCallbacks(RENEW);
        active.clear();
        try {
            if (cpu != null && cpu.isHeld()) {
                cpu.release();
                DiagnosticLog.event("screen-off", "cpu released");
            }
        } catch (RuntimeException error) {
            DiagnosticLog.event("screen-off", "release failed " + error.getClass().getName());
        }
    }
}
