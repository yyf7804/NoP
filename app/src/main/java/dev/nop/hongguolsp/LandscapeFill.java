package dev.nop.hongguolsp;

import android.app.Activity;
import android.content.res.Configuration;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface.HookHandle;

/** Temporarily uses the host's centered aspect-fill mode for the selected landscape render. */
final class LandscapeFill {
    private static final int FILL = 9;
    private static final Set<Class<?>> INSTALLED =
            Collections.newSetFromMap(new WeakHashMap<Class<?>, Boolean>());
    private static final Map<View, WeakReference<LandscapeFill>> ACTIVE = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> CROP_LAYOUT = new ThreadLocal<>();
    private static boolean reported;

    private WeakReference<Activity> owner = new WeakReference<>(null);
    private WeakReference<Object> adapter = new WeakReference<>(null);
    private WeakReference<View> render = new WeakReference<>(null);
    private String videoId;
    private Snapshot original;
    private boolean thresholdOnly;
    private boolean applying;
    private final LandscapeViewport viewport = new LandscapeViewport();

    static synchronized void install(ClassLoader loader) {
        for (String name : new String[] {"xc5.q", "xc5.t", "xc5.i"}) {
            Class<?> type = HostReflection.findClassIfExists(name, loader);
            if (type == null || INSTALLED.contains(type)) {
                continue;
            }
            try {
                Hooks.hook(type.getDeclaredMethod("setDisplayMode", int.class), "landscape-fill", chain -> {
                    View view = (View) chain.getThisObject();
                    LandscapeFill session;
                    synchronized (ACTIVE) {
                        WeakReference<LandscapeFill> reference = ACTIVE.get(view);
                        session = reference == null ? null : reference.get();
                    }
                    if (session == null || session.applying) {
                        return chain.proceed();
                    }
                    // Restore helper history before the host applies its next genuine request.
                    session.restore();
                    Object result = chain.proceed();
                    if (session.eligible(view)) {
                        session.apply(view);
                    }
                    return result;
                });
                INSTALLED.add(type);
            } catch (ReflectiveOperationException | RuntimeException error) {
                report(error);
            }
        }
        installLegacyLayout(loader);
    }

    private static void installLegacyLayout(ClassLoader loader) {
        Class<?> helper = HostReflection.findClassIfExists("xc5.v", loader);
        Class<?> thresholds = HostReflection.findClassIfExists("xc5.v$a", loader);
        if (helper == null || thresholds == null || INSTALLED.contains(helper)) {
            return;
        }
        HookHandle layout = null;
        try {
            layout = Hooks.hook(helper.getDeclaredMethod("b"), "landscape-fill", chain -> {
                Object view = HostReflection.getObjectField(chain.getThisObject(), "b");
                LandscapeFill session = null;
                synchronized (ACTIVE) {
                    WeakReference<LandscapeFill> reference = ACTIVE.get(view);
                    session = reference == null ? null : reference.get();
                }
                boolean crop = Looper.myLooper() == Looper.getMainLooper()
                        && view instanceof View && session != null && session.isApplied()
                        && HostReflection.getIntField(chain.getThisObject(), "j") == FILL
                        && session.eligible((View) view);
                Boolean previous = CROP_LAYOUT.get();
                CROP_LAYOUT.set(crop);
                try {
                    return chain.proceed();
                } finally {
                    if (previous == null) {
                        CROP_LAYOUT.remove();
                    } else {
                        CROP_LAYOUT.set(previous);
                    }
                }
            });
            Hooks.hook(thresholds.getDeclaredMethod("b", int.class, int.class, int.class, int.class),
                    "landscape-fill", chain -> Boolean.TRUE.equals(CROP_LAYOUT.get())
                            ? false : chain.proceed());
            INSTALLED.add(helper);
        } catch (ReflectiveOperationException | RuntimeException error) {
            if (layout != null) {
                layout.unhook();
            }
            report(error);
        }
    }

    void update(Activity activity, Object current, String playingId, boolean hide) {
        if (!hide || playingId == null || activity.getResources().getConfiguration().orientation
                != Configuration.ORIENTATION_LANDSCAPE) {
            clear();
            return;
        }
        try {
            View view = renderFor(current);
            if (view != render.get() || adapter.get() != current || !playingId.equals(videoId)) {
                clear();
            }
            if (view == null || !view.isAttachedToWindow()
                    || view.getRootView() != activity.getWindow().getDecorView()) {
                clear();
                return;
            }
            viewport.update(view);
            if (original == null) {
                owner = new WeakReference<>(activity);
                adapter = new WeakReference<>(current);
                render = new WeakReference<>(view);
                videoId = playingId;
                apply(view);
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            clear();
            report(error);
        }
    }

    boolean isApplied() {
        return original != null || viewport.isApplied();
    }

    void clear() {
        restore();
        viewport.clear();
        owner.clear();
        adapter.clear();
        render.clear();
        videoId = null;
    }

    private boolean eligible(View view) {
        Activity activity = owner.get();
        Object current = adapter.get();
        return activity != null && !activity.isFinishing() && !activity.isDestroyed()
                && ModuleSettings.isHidePlayerControlsEnabled()
                && activity.getResources().getConfiguration().orientation
                        == Configuration.ORIENTATION_LANDSCAPE
                && view.isAttachedToWindow() && view.getRootView() == activity.getWindow().getDecorView()
                && current != null && videoId != null
                && videoId.equals(EpisodePlayback.playingVideoId(current))
                && view == renderFor(current);
    }

    private static View renderFor(Object adapter) {
        Object player = EpisodePlayback.initializedPlayer(adapter);
        if (player == null) {
            return null;
        }
        Object holder = HostReflection.callMethod(player, "getSurfaceHolder");
        Object view = holder == null ? null : HostReflection.callMethod(holder, "getView");
        return view instanceof View ? (View) view : null;
    }

    private void apply(View view) throws ReflectiveOperationException {
        if (!INSTALLED.contains(view.getClass())) {
            return;
        }
        Snapshot saved = Snapshot.read(view);
        if (saved == null) {
            return;
        }
        boolean nativeFill = saved.mode == FILL;
        if (nativeFill && ("xc5.i".equals(view.getClass().getName())
                || !"xc5.v".equals(HostReflection.getObjectField(view, "a").getClass().getName()))) {
            return;
        }
        original = saved;
        thresholdOnly = nativeFill;
        synchronized (ACTIVE) {
            ACTIVE.put(view, new WeakReference<>(this));
        }
        // A native mode 9 may still hit the old renderer's crop threshold. Track
        // that layout scope without taking ownership of its existing mode state.
        if (nativeFill) {
            view.requestLayout();
            return;
        }
        applying = true;
        try {
            HostReflection.callMethod(view, "setDisplayMode", FILL);
            saved.captureFillMargin(view);
            view.requestLayout(); // TTPlayerView's setter alone does not request layout.
        } catch (RuntimeException error) {
            restore();
            throw error;
        } finally {
            applying = false;
        }
    }

    private void restore() {
        View view = render.get();
        Snapshot saved = original;
        boolean wasThresholdOnly = thresholdOnly;
        original = null;
        thresholdOnly = false;
        if (view == null || saved == null) {
            return;
        }
        synchronized (ACTIVE) {
            ACTIVE.remove(view);
        }
        if (wasThresholdOnly) {
            view.requestLayout();
            return;
        }
        applying = true;
        try {
            // Invoke the native setter for its layout work, then restore its full mode history.
            boolean restoreMargin = saved.ownsMargin(view);
            ViewGroup.LayoutParams params = view.getLayoutParams();
            int topMargin = restoreMargin ? saved.topMargin
                    : params instanceof ViewGroup.MarginLayoutParams
                            ? ((ViewGroup.MarginLayoutParams) params).topMargin : 0;
            try {
                if (params instanceof ViewGroup.MarginLayoutParams || "xc5.i".equals(view.getClass().getName())) {
                    HostReflection.callMethod(view, "setDisplayMode", saved.mode);
                }
            } finally {
                saved.restoreState(view);
                if (params != null && view.getLayoutParams() == params
                        && params instanceof ViewGroup.MarginLayoutParams) {
                    ((ViewGroup.MarginLayoutParams) params).topMargin = topMargin;
                }
                view.requestLayout();
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            report(error);
        } finally {
            applying = false;
        }
    }

    private static void report(Throwable error) {
        if (!reported) {
            reported = true;
            Hooks.log("[NoP] landscape fill unavailable: " + error);
        }
    }

    /** Only mode history and the setter's top margin are changed, never video dimensions. */
    private static final class Snapshot {
        final int mode;
        final Object state;
        final int backup;
        final float ratio;
        final WeakReference<ViewGroup.LayoutParams> layout;
        final int topMargin;
        int fillTopMargin;

        Snapshot(View view, int mode, Object state, int backup, float ratio) {
            this.mode = mode;
            this.state = state;
            this.backup = backup;
            this.ratio = ratio;
            ViewGroup.LayoutParams params = view.getLayoutParams();
            layout = new WeakReference<>(params);
            topMargin = params instanceof ViewGroup.MarginLayoutParams
                    ? ((ViewGroup.MarginLayoutParams) params).topMargin : 0;
        }

        static Snapshot read(View view) {
            String name = view.getClass().getName();
            if ("xc5.i".equals(name)) {
                return new Snapshot(view, HostReflection.getIntField(view, "m"), null,
                        HostReflection.getIntField(view, "n"), (Float) HostReflection.getObjectField(view, "o"));
            }
            if (!"xc5.q".equals(name) && !"xc5.t".equals(name)) {
                return null;
            }
            if (!(view.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) {
                return null;
            }
            Object helper = HostReflection.getObjectField(view, "a");
            if ("xc5.v".equals(helper.getClass().getName())) {
                return new Snapshot(view, HostReflection.getIntField(helper, "j"), null,
                        HostReflection.getIntField(helper, "k"),
                        (Float) HostReflection.getObjectField(helper, "l"));
            }
            if ("xc5.y".equals(helper.getClass().getName())) {
                Object state = HostReflection.getObjectField(helper, "j");
                return new Snapshot(view, HostReflection.getIntField(state, "a"), state, 0, 0);
            }
            return null;
        }

        void restoreState(View view) throws ReflectiveOperationException {
            if ("xc5.i".equals(view.getClass().getName())) {
                write(view, "m", mode);
                write(view, "n", backup);
                write(view, "o", ratio);
            } else {
                Object helper = HostReflection.getObjectField(view, "a");
                if (state != null) {
                    write(helper, "j", state);
                } else {
                    write(helper, "j", mode);
                    write(helper, "k", backup);
                    write(helper, "l", ratio);
                }
            }
        }

        void captureFillMargin(View view) {
            ViewGroup.LayoutParams params = view.getLayoutParams();
            fillTopMargin = params instanceof ViewGroup.MarginLayoutParams
                    ? ((ViewGroup.MarginLayoutParams) params).topMargin : 0;
        }

        boolean ownsMargin(View view) {
            ViewGroup.LayoutParams params = view.getLayoutParams();
            return params != null && params == layout.get()
                    && params instanceof ViewGroup.MarginLayoutParams
                    && ((ViewGroup.MarginLayoutParams) params).topMargin == fillTopMargin;
        }

        private static void write(Object object, String name, Object value)
                throws ReflectiveOperationException {
            Field field = object.getClass().getField(name);
            field.set(object, value);
        }
    }
}
