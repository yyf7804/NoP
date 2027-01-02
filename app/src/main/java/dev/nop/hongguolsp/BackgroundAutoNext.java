package dev.nop.hongguolsp;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface;

/** Shares one reversible audio mode between the current episode and background transitions. */
final class BackgroundAutoNext {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Set<Class<?>> HOOKED =
            Collections.newSetFromMap(new WeakHashMap<Class<?>, Boolean>());
    private static final ModuleSettings.ChangeListener SETTINGS = () -> {
        if (!ModuleSettings.isBackgroundPlaybackEnabled()) {
            PlaybackForeground.stop();
            onForeground();
        }
    };
    private static boolean installed;
    private static boolean loggedFailure;
    // Only accessed on the main thread. A scope lasts one host method invocation.
    private static final ThreadLocal<Request> REQUEST = new ThreadLocal<>();
    private static Session session;

    private BackgroundAutoNext() {
    }

    static synchronized void install(ClassLoader loader) {
        Class<?> pager = HostReflection.findClassIfExists("androidx.viewpager2.widget.ViewPager2", loader);
        if (pager == null) {
            return;
        }
        if (!installed) {
            installed = true;
            ModuleSettings.addChangeListener(SETTINGS);
            Hooks.all(View.class, "isShown", "auto-next", chain -> {
                Request scope = REQUEST.get();
                if (scope != null && scope.deferred && scope.pager == chain.getThisObject()
                        && !scope.checkedVisibility) {
                    // Only the deferred auto-next callback's check of its own pager.
                    // Leave the fragment, purchase mask and item checks to the host.
                    scope.checkedVisibility = true;
                    return true;
                }
                return chain.proceed();
            });
        }
        for (PlaybackHost.Profile profile : PlaybackHost.available(loader)) {
            installProfile(profile, loader);
        }
        installPager(pager);
    }

    private static void installProfile(PlaybackHost.Profile profile, ClassLoader loader) {
        Class<?> adapter = HostReflection.findClass(profile.adapterClass, loader);
        if (HOOKED.add(adapter)) {
            Hooks.all(adapter, profile.next, "auto-next", new RequestHook(false));
            Hooks.all(adapter, "release", "auto-next", Hooks.before(chain -> {
                if (Looper.myLooper() == Looper.getMainLooper()
                        && session != null && session.adapter.get() == chain.getThisObject()) {
                    onForeground();
                }
            }));
        }
        Class<?> deferred = HostReflection.findClassIfExists(profile.deferredClass, loader);
        if (deferred != null && profile.supportsDeferred(deferred, adapter) && HOOKED.add(deferred)) {
            Hooks.all(deferred, "invoke", "auto-next", new RequestHook(true));
        }
        Class<?> player = HostReflection.findClassIfExists(profile.playerClass, loader);
        if (player != null && HOOKED.add(player)) {
            // Ordinary start, pre-rendered item, shared player and resume all converge
            // here after the adapter has selected its actual player (including pool hits).
            XposedInterface.Hooker starting = Hooks.before(chain -> {
                if (Looper.myLooper() != Looper.getMainLooper() || session == null
                        || session.owner.get() == null
                        || HongguoLspModule.backgroundEpisode() != session.owner.get()) {
                    return;
                }
                try {
                    session.beforeStart(chain.getThisObject());
                } catch (Throwable error) {
                    report(error);
                }
            });
            for (String method : profile.starts) {
                Hooks.all(player, method, "auto-next", starting);
            }
            // An already-playing player may replace its engine without another play event.
            Hooks.all(player, profile.engineCreated, "auto-next", Hooks.after(chain ->
                    recheckAudio(chain.getThisObject(), false)));
            Hooks.all(player, "setRadioMode", "auto-next", Hooks.after(chain -> {
                // Ignore our own enable call, and leave the host's operation untouched.
                if (chain.getArgs().size() == 1 && Boolean.FALSE.equals(chain.getArg(0))) {
                    recheckAudio(chain.getThisObject(), true);
                }
            }));
            Hooks.all(player, "release", "auto-next", Hooks.before(chain -> {
                if (Looper.myLooper() == Looper.getMainLooper() && session != null
                        && session.player.get() == chain.getThisObject()) {
                    session.restorePlayer();
                }
            }));
        }
    }

    private static void installPager(Class<?> pager) {
        if (HOOKED.add(pager)) {
            Hooks.all(pager, "setCurrentItem", "auto-next", chain -> {
                Request scope = REQUEST.get();
                if (scope == null || chain.getThisObject() != scope.pager
                        || chain.getArgs().size() != 2
                        || (Integer) chain.getArg(0) != scope.policy.target
                        || HongguoLspModule.backgroundEpisode() != scope.owner) {
                    return chain.proceed();
                }
                AutoNextPolicy prepared = null;
                Object[] arguments = null;
                try {
                    // The host has now approved this item. A smooth scroll needs window frames.
                    if (session != null && session.adapter.get() != scope.adapter) {
                        onForeground();
                    }
                    if (session == null) {
                        session = new Session(scope.owner, scope.adapter);
                    }
                    session.prepare(scope.policy);
                    DiagnosticLog.event("auto-next", "requested from=" + scope.policy.from
                            + " target=" + scope.policy.target + " smooth=false");
                    arguments = chain.getArgs().toArray();
                    arguments[1] = false;
                    prepared = scope.policy;
                } catch (Throwable error) {
                    onForeground();
                    report(error);
                }
                try {
                    return arguments == null ? chain.proceed() : chain.proceed(arguments);
                } catch (Throwable error) {
                    if (prepared != null && session != null && session.pending == prepared) {
                        onForeground();
                    }
                    throw error;
                }
            });
        }
    }

    private static void recheckAudio(Object player, boolean radioDisabled) {
        if (Looper.myLooper() == Looper.getMainLooper() && session != null
                && session.player.get() == player && session.owner.get() != null
                && HongguoLspModule.backgroundEpisode() == session.owner.get()) {
            if (radioDisabled) {
                session.audio.markRadioDisabled(player);
            }
            ScreenOffPlayback.scheduleCheck();
        }
    }

    // No selection, layout, or adapter background flag changes for the already playing item.
    static boolean useBackgroundAudio(Activity owner, Object adapter, Object player) {
        if (HongguoLspModule.backgroundEpisode() != owner
                || !ScreenOffPlayback.allowsAudioOnly(owner)) {
            return false;
        }
        if (session == null) {
            session = new Session(owner, adapter);
        } else if (session.owner.get() != owner || session.adapter.get() != adapter
                || (session.pending != null
                        && !session.profile.matchesTarget(adapter, player, session.pending))) {
            return false;
        }
        try {
            session.enableAudio(adapter, player);
        } catch (Throwable error) {
            session.restorePlayer();
            report(error);
            return false;
        }
        return true;
    }

    static void onForeground() {
        ScreenOffPlayback.release();
        Session old = session;
        session = null;
        if (old != null) {
            old.restore();
        }
    }

    static void onDestroyed(Activity activity) {
        if (session != null && session.owner.get() == activity) {
            onForeground();
        }
    }

    private static void report(Throwable error) {
        if (!loggedFailure) {
            loggedFailure = true;
            Hooks.log("[NoP] background auto-next unavailable: " + error);
            DiagnosticLog.event("auto-next-error", error.getClass().getName());
        }
    }

    private static final class Request {
        final Activity owner;
        final View pager;
        final Object adapter;
        final AutoNextPolicy policy;
        final boolean deferred;
        final Request previous;
        boolean checkedVisibility;

        Request(Activity owner, View pager, Object adapter, AutoNextPolicy policy, boolean deferred) {
            this.owner = owner;
            this.pager = pager;
            this.adapter = adapter;
            this.policy = policy;
            this.deferred = deferred;
            previous = REQUEST.get();
        }
    }

    private static final class RequestHook implements XposedInterface.Hooker {
        final boolean deferred;

        RequestHook(boolean deferred) {
            this.deferred = deferred;
        }

        @Override
        public Object intercept(XposedInterface.Chain chain) throws Throwable {
            Request request = createRequest(chain);
            if (request == null) {
                return chain.proceed();
            }
            REQUEST.set(request);
            try {
                return chain.proceed();
            } finally {
                if (request.previous == null) {
                    REQUEST.remove();
                } else {
                    REQUEST.set(request.previous);
                }
            }
        }

        private Request createRequest(XposedInterface.Chain chain) {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                return null;
            }
            Activity owner = HongguoLspModule.backgroundEpisode();
            if (owner == null || !ScreenOffPlayback.allowsAudioOnly(owner)) {
                return null;
            }
            try {
                Object adapter = deferred ? HostReflection.getObjectField(chain.getThisObject(), "b")
                        : chain.getThisObject();
                PlaybackHost.Profile profile = PlaybackHost.adapter(adapter);
                View pager = (View) HostReflection.getObjectField(adapter, "k");
                if (pager == null || !pager.isAttachedToWindow()
                        || pager.getRootView() != owner.getWindow().getDecorView()) {
                    return null;
                }
                int target = deferred ? HostReflection.getIntField(chain.getThisObject(), "e")
                        : (Integer) chain.getArg(0);
                AutoNextPolicy policy = profile.transition(adapter, target);
                if (policy != null) {
                    return new Request(owner, pager, adapter, policy, deferred);
                }
            } catch (Throwable error) {
                report(error);
            }
            return null;
        }
    }

    private static final class Session implements Runnable {
        final WeakReference<Activity> owner;
        final WeakReference<Object> adapter;
        final PlaybackHost.Profile profile;
        boolean originalBackground;
        WeakReference<Object> player = new WeakReference<>(null);
        final BackgroundAudioMode audio;
        AutoNextPolicy pending;
        int attempts;

        Session(Activity activity, Object current) {
            owner = new WeakReference<>(activity);
            adapter = new WeakReference<>(current);
            profile = PlaybackHost.adapter(current);
            audio = new BackgroundAudioMode(profile);
        }

        void prepare(AutoNextPolicy policy) {
            restorePlayer();
            // Preserve the adapter's own background selection flag.
            if (pending == null) {
                originalBackground = HostReflection.getBooleanField(adapter.get(), profile.background);
            }
            MAIN.removeCallbacks(this);
            pending = policy;
            HostReflection.callMethod(adapter.get(), profile.setBackground, true);
            attempts = 0;
            MAIN.post(this);
        }

        void beforeStart(Object next) {
            Object current = adapter.get();
            if (current != null && profile.matchesTarget(current, next, pending)) {
                enableAudio(current, next);
            }
        }

        void enableAudio(Object current, Object next) {
            if (player.get() != next) {
                restorePlayer();
                player = new WeakReference<>(next);
            }
            // Allow the play command to run without waiting for Surface creation.
            // Do not change the adjacent player or the adapter's player factory.
            Object players = HostReflection.callMethod(current, profile.handler);
            if (audio.enable(next, HostReflection.getBooleanField(players, "h"))) {
                DiagnosticLog.event(pending == null ? "screen-off" : "auto-next-player",
                        "audio-only " + DiagnosticLog.identity(next));
            }
        }

        void restorePlayer() {
            Object previous = player.get();
            player.clear();
            if (previous != null) {
                ScreenOffPlayback.releasePlayer(previous);
                try {
                    audio.restore();
                    DiagnosticLog.event(pending == null ? "screen-off" : "auto-next-player",
                            "restore " + DiagnosticLog.identity(previous));
                } catch (Throwable error) {
                    report(error);
                }
            }
        }

        @Override
        public void run() {
            Activity activity = owner.get();
            Object current = adapter.get();
            AutoNextPolicy policy = pending;
            if (this != session) {
                return;
            }
            if (current == null || activity == null || HongguoLspModule.backgroundEpisode() != activity) {
                onForeground();
                return;
            }
            try {
                View pager = (View) HostReflection.getObjectField(current, "k");
                ViewGroup list = (ViewGroup) HostReflection.getObjectField(current, "p");
                if (!pager.isAttachedToWindow() || pager.getRootView() != activity.getWindow().getDecorView()
                        || list.getParent() != pager) {
                    onForeground();
                    return;
                }
                int selected = HostReflection.getIntField(current, profile.position);
                int position = (Integer) HostReflection.callMethod(pager, "getCurrentItem");
                String id = (String) HostReflection.callMethod(current, profile.videoId, policy.target);
                if (!policy.matches(position, selected, id)) {
                    onForeground();
                    return;
                }
                if (list.isInLayout() || Boolean.TRUE.equals(
                        HostReflection.callMethod(list, "isComputingLayout"))) {
                    if (++attempts <= 2) {
                        MAIN.postDelayed(this, 50);
                    } else {
                        Hooks.log("[NoP] background auto-next layout still busy");
                        DiagnosticLog.event("auto-next", "layout busy");
                        onForeground();
                    }
                    return;
                }
                // ViewPager2 normally dispatches selection inline. Only deliver a missing selection.
                if (selected == policy.from) {
                    HostReflection.callMethod(current, profile.selected, policy.target);
                }
                if (this != session || pending != policy) {
                    return;
                }
                if (HostReflection.getIntField(current, profile.position) != policy.target) {
                    onForeground();
                    return;
                }
                // While stopped, Android can defer the requested layout until foreground.
                // Bind the selected holder so the host's queued play command can run.
                int width = list.getWidth();
                int height = list.getHeight();
                if (width > 0 && height > 0 && (list.isLayoutRequested()
                        || HostReflection.callMethod(current, profile.holder) == null)) {
                    list.forceLayout();
                    list.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
                    list.layout(list.getLeft(), list.getTop(), list.getRight(), list.getBottom());
                }
                if (this != session || pending != policy) {
                    return;
                }
                boolean ready = HostReflection.callMethod(current, profile.holder) != null;
                if (!ready && ++attempts <= 2) {
                    MAIN.postDelayed(this, 100);
                    return;
                }
                if (ready) {
                    // A pre-rendered player may already be playing without another play event.
                    ScreenOffPlayback.scheduleCheck();
                }
                Hooks.log("[NoP] background auto-next selected " + policy.target
                        + ", holder ready=" + ready);
                DiagnosticLog.event("auto-next", "selected=" + policy.target + " holderReady=" + ready);
                if (!ready) {
                    onForeground();
                }
            } catch (Throwable error) {
                onForeground();
                report(error);
            }
        }

        void restore() {
            MAIN.removeCallbacks(this);
            restorePlayer();
            Object current = adapter.get();
            if (current == null || pending == null) {
                return;
            }
            try {
                HostReflection.callMethod(current, profile.setBackground, originalBackground);
            } catch (Throwable error) {
                report(error);
            }
        }
    }
}
