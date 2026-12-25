package dev.nop.hongguolsp;

import android.app.Activity;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.lang.ref.WeakReference;

/** A non-sticky, user-visible media foreground lease on the host's existing service. */
final class PlaybackForeground {
    private static final String SERVICE =
            "com.dragon.read.polaris.video.medianotification.SeriesMediaPlaybackService";
    private static final String ACTION = "dev.nop.hongguolsp.action.EPISODE_FOREGROUND";
    private static final String GENERATION = "dev.nop.hongguolsp.extra.FOREGROUND_GENERATION";
    private static final String CHANNEL = "nop_episode_playback";
    private static final int NOTIFICATION_ID = 0x4e6f50;
    private static final int MEDIA_PLAYBACK = 2;
    private static final long RECHECK_MS = 7_000;
    private static final long HANDOFF_MS = 2_000;
    private static final long START_TIMEOUT_MS = 8_000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable CHECK = PlaybackForeground::check;
    private static Application application;
    private static boolean installed;
    private static WeakReference<Activity> owner = new WeakReference<>(null);
    private static WeakReference<Service> service = new WeakReference<>(null);
    private static boolean requested;
    private static boolean owned;
    private static long generation;
    private static long requestedAt;
    private static long missingSince;
    private static int ownStartId;
    private static int latestStartId;

    private PlaybackForeground() {
    }

    static void install(Application app) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> install(app));
            return;
        }
        if (installed || app == null) {
            return;
        }
        Class<?> type = HostReflection.findClassIfExists(SERVICE, app.getClassLoader());
        if (type == null) {
            event("service unavailable");
            return;
        }
        application = app;
        int count = Hooks.all(type, "onStartCommand", "episode-foreground", chain -> {
            Service current = (Service) chain.getThisObject();
            Intent intent = chain.getArgs().isEmpty() ? null : (Intent) chain.getArg(0);
            int startId = chain.getArgs().size() >= 3 ? (Integer) chain.getArg(2) : 0;
            if (intent == null || !ACTION.equals(intent.getAction())) {
                // A real host request wins. Do not call stopForeground/stopSelf here.
                if (service.get() == current || requested) {
                    abandon();
                    event("native service request");
                }
                return chain.proceed();
            }
            handleStart(current, intent, startId);
            return Service.START_NOT_STICKY;
        });
        if (count == 0) {
            application = null;
            event("service hook unavailable");
            return;
        }
        for (String method : new String[] {"onTaskRemoved", "onDestroy"}) {
            Hooks.all(type, method, "episode-foreground", Hooks.before(chain -> {
                if (service.get() == chain.getThisObject()
                        || ("onTaskRemoved".equals(method) && requested)) {
                    // The host owns these lifecycle callbacks, including its own stopSelf.
                    // A previous instance's delayed destruction cannot revoke a new start.
                    abandon();
                    event("native service lifecycle");
                }
            }));
        }
        installed = true;
    }

    static void start(Activity activity) {
        if (activity == null) {
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            WeakReference<Activity> weak = new WeakReference<>(activity);
            MAIN.post(() -> start(weak.get()));
            return;
        }
        if (!installed || application == null) {
            return;
        }
        if (requested && owner.get() == activity) {
            return;
        }
        if (requested || owned) {
            stop();
        }
        if (!canOwn(activity)) {
            event("skipped without background episode");
            return;
        }
        if (!playing(activity)) {
            event("skipped without selected playing episode");
            return;
        }
        owner = new WeakReference<>(activity);
        requested = true;
        requestedAt = SystemClock.uptimeMillis();
        missingSince = 0;
        long token = ++generation;
        Intent intent = new Intent(ACTION)
                .setComponent(new ComponentName(application.getPackageName(), SERVICE))
                .putExtra(GENERATION, token);
        try {
            // Requested synchronously while the pausing Activity still has visible-start eligibility.
            // No startForegroundService deadline is introduced during fast Activity transitions.
            if (application.startService(intent) == null) {
                throw new IllegalStateException("Service start unavailable");
            }
            event("requested");
            schedule(RECHECK_MS);
        } catch (RuntimeException error) {
            failure(error);
            stop();
        }
    }

    static void stop() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(PlaybackForeground::stop);
            return;
        }
        Service current = service.get();
        boolean release = owned && current != null && ownStartId > 0
                && ownStartId == latestStartId;
        int startId = ownStartId;
        // Revoke the lease before stopSelfResult can synchronously dispatch destruction.
        abandon();
        if (!release || nativeSession(current)) {
            return;
        }
        try {
            // false means Android already knows a newer request: its foreground state is untouched.
            if (current.stopSelfResult(startId)) {
                current.stopForeground(Service.STOP_FOREGROUND_REMOVE);
                event("released");
            }
        } catch (RuntimeException error) {
            failure(error);
        }
    }

    static void onDestroyed(Activity activity) {
        if (activity == null) {
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            WeakReference<Activity> weak = new WeakReference<>(activity);
            MAIN.post(() -> onDestroyed(weak.get()));
            return;
        }
        if (owner.get() == activity) {
            stop();
        }
    }

    static void onPlayerState(Object ignored, int state) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> onPlayerState(null, state));
            return;
        }
        if (requested || owned) {
            // Observe the selected player, not the callback's possibly-preloaded player.
            check();
        }
    }

    private static void handleStart(Service current, Intent intent, int startId) {
        try {
            boolean alreadyOurs = owned && service.get() == current;
            // A real native session, or a different foreground owner, must never be taken over.
            if (nativeSession(current) || (!alreadyOurs && foregroundType(current) != 0)) {
                if (requested || owned) {
                    abandon();
                }
                event("native foreground retained");
                return;
            }
            long token = intent.getLongExtra(GENERATION, -1);
            Activity activity = owner.get();
            if (alreadyOurs) {
                // Even a duplicate/late private start is still the newest Android startId.
                // Keep stopSelfResult aligned without granting that stale token a new lease.
                latestStartId = startId;
                ownStartId = startId;
                if (token != generation) {
                    return;
                }
            }
            if (!requested || token != generation || !canOwn(activity) || !playing(activity)) {
                // A late delivery of our canceled start may stop only that exact latest start.
                if (!alreadyOurs && startId > 0) {
                    current.stopSelfResult(startId);
                }
                if (alreadyOurs && token == generation) {
                    stop();
                } else if (token == generation) {
                    abandon();
                }
                return;
            }
            latestStartId = startId;
            if (alreadyOurs) {
                ownStartId = startId;
                schedule(RECHECK_MS);
                return;
            }
            Notification notification = notification(activity);
            if (Build.VERSION.SDK_INT >= 29) {
                current.startForeground(NOTIFICATION_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                current.startForeground(NOTIFICATION_ID, notification);
            }
            service = new WeakReference<>(current);
            ownStartId = startId;
            owned = true;
            missingSince = 0;
            event("foreground acquired");
            schedule(RECHECK_MS);
        } catch (RuntimeException error) {
            failure(error);
            if (owned && service.get() == current) {
                stop();
            } else {
                abandon();
                if (!nativeSession(current) && foregroundType(current) == 0 && startId > 0) {
                    try {
                        current.stopSelfResult(startId);
                    } catch (RuntimeException ignored) {
                        // Original lifecycle remains untouched when Android denies a stop.
                    }
                }
            }
        }
    }

    private static void check() {
        MAIN.removeCallbacks(CHECK);
        if (!requested && !owned) {
            return;
        }
        Activity activity = owner.get();
        Service current = service.get();
        if (!canOwn(activity)) {
            stop();
            return;
        }
        if (owned && (current == null || nativeSession(current))) {
            // A session may be assigned by native code without another start command.
            abandon();
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (!owned && now - requestedAt >= START_TIMEOUT_MS) {
            event("start timeout");
            stop();
            return;
        }
        if (playing(activity)) {
            missingSince = 0;
            schedule(RECHECK_MS);
            return;
        }
        if (missingSince == 0) {
            missingSince = now;
        }
        long remaining = HANDOFF_MS - (now - missingSince);
        if (remaining <= 0) {
            event("playback ended");
            stop();
        } else {
            schedule(remaining);
        }
    }

    private static boolean canOwn(Activity activity) {
        try {
            return activity != null && !activity.isFinishing() && !activity.isDestroyed()
                    && ModuleSettings.isBackgroundPlaybackEnabled()
                    && HongguoLspModule.backgroundEpisode() == activity;
        } catch (RuntimeException error) {
            failure(error);
            return false;
        }
    }

    private static boolean playing(Activity activity) {
        try {
            return ScreenOffPlayback.isPlayingEpisode(activity);
        } catch (RuntimeException error) {
            failure(error);
            return false;
        }
    }

    private static boolean nativeSession(Service current) {
        try {
            return HostReflection.getObjectField(current, "a") != null;
        } catch (RuntimeException error) {
            failure(error);
            return true;
        }
    }

    private static int foregroundType(Service current) {
        if (Build.VERSION.SDK_INT < 29) {
            return 0;
        }
        try {
            return current.getForegroundServiceType();
        } catch (RuntimeException error) {
            failure(error);
            return MEDIA_PLAYBACK; // Unknown ownership is treated as native.
        }
    }

    @SuppressWarnings("deprecation")
    private static Notification notification(Activity activity) {
        NotificationManager manager = (NotificationManager) application.getSystemService(
                Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            throw new IllegalStateException("Notification service unavailable");
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL, "NoP 剧集后台播放",
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("剧集正在后台播放时保持可见的媒体服务");
        channel.setSound(null, null);
        channel.enableVibration(false);
        manager.createNotificationChannel(channel);
        Intent back = activity.getIntent() == null ? new Intent() : new Intent(activity.getIntent());
        back.setComponent(activity.getComponentName())
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent content = PendingIntent.getActivity(application, NOTIFICATION_ID, back, flags);
        Notification.Builder builder = new Notification.Builder(application, CHANNEL);
        int icon = application.getApplicationInfo().icon;
        return builder.setSmallIcon(icon != 0 ? icon : android.R.drawable.ic_media_play)
                .setContentTitle("NoP 剧集正在后台播放")
                .setContentText("点此返回剧集，暂停或退出播放后自动结束")
                .setContentIntent(content)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .build();
    }

    private static void schedule(long delay) {
        MAIN.removeCallbacks(CHECK);
        MAIN.postDelayed(CHECK, delay);
    }

    private static void abandon() {
        MAIN.removeCallbacks(CHECK);
        requested = false;
        owned = false;
        ownStartId = 0;
        latestStartId = 0;
        missingSince = 0;
        generation++;
        owner.clear();
        service.clear();
        if (application != null) {
            try {
                NotificationManager manager = (NotificationManager) application.getSystemService(
                        Context.NOTIFICATION_SERVICE);
                if (manager != null) {
                    manager.cancel(NOTIFICATION_ID);
                }
            } catch (RuntimeException error) {
                failure(error);
            }
        }
    }

    private static void event(String detail) {
        DiagnosticLog.event("playback-foreground", detail);
        Hooks.log("[NoP] playback foreground " + detail);
    }

    private static void failure(Throwable error) {
        event(error.getClass().getSimpleName());
    }
}
