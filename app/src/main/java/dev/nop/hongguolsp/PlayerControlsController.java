package dev.nop.hongguolsp;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Keeps render surfaces and their navigation ancestors while hiding episode overlays. */
final class PlayerControlsController {
    private static final Object LOCK = new Object();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<Activity, Screen> SCREENS = new WeakHashMap<>();
    private static final Map<View, WeakReference<Screen>> ROOTS = new WeakHashMap<>();
    private static final Map<View, HiddenView> HIDDEN = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> APPLYING = new ThreadLocal<>();
    private static boolean installed;

    // ModuleSettings deliberately keeps listeners weakly; retain this one for process lifetime.
    private static final ModuleSettings.ChangeListener SETTINGS_LISTENER =
            PlayerControlsController::onSettingsChanged;

    private static final RenderPathPolicy.Tree<View> VIEW_TREE =
            new RenderPathPolicy.Tree<View>() {
                @Override
                public List<View> childrenOf(View view) {
                    if (!(view instanceof ViewGroup)) {
                        return Collections.emptyList();
                    }
                    ViewGroup group = (ViewGroup) view;
                    List<View> children = new ArrayList<>(group.getChildCount());
                    for (int index = 0; index < group.getChildCount(); index++) {
                        children.add(group.getChildAt(index));
                    }
                    return children;
                }

                @Override
                public boolean isRender(View view) {
                    return "VIDEO_VIEW_TAG".equals(view.getTag())
                            && (view instanceof SurfaceView || view instanceof TextureView);
                }

                @Override
                public boolean isGestureLayer(View view) {
                    return ("com.dragon.read.component.shortvideo.impl.shortserieslayer.speed."
                            + "VideoGestureDetectLayout").equals(view.getClass().getName());
                }

                @Override
                public boolean isNavigation(View view) {
                    // Avoid linking the module to the host's AndroidX classes.
                    for (Class<?> type = view.getClass(); type != null;
                            type = type.getSuperclass()) {
                        String name = type.getName();
                        if ("androidx.recyclerview.widget.RecyclerView".equals(name)
                                || "androidx.viewpager2.widget.ViewPager2".equals(name)
                                || "androidx.viewpager.widget.ViewPager".equals(name)
                                || "android.support.v4.view.ViewPager".equals(name)
                                || "android.support.v7.widget.RecyclerView".equals(name)) {
                            return true;
                        }
                    }
                    return false;
                }
            };

    private PlayerControlsController() {
    }

    static synchronized void install(ClassLoader loader) {
        EpisodePlayback.install(loader);
        LandscapeFill.install(loader);
        if (installed) {
            return;
        }
        installed = true;
        ModuleSettings.addChangeListener(SETTINGS_LISTENER);

        Hooks.all(Activity.class, "onConfigurationChanged", "controls", Hooks.after(chain -> {
            onPlaybackChanged();
        }));

        Hooks.all(View.class, "setVisibility", "controls", chain -> {
            if (Boolean.TRUE.equals(APPLYING.get())) {
                return chain.proceed();
            }
            View view = (View) chain.getThisObject();
            boolean hide = false;
            synchronized (LOCK) {
                HiddenView hidden = HIDDEN.get(view);
                if (hidden != null) {
                    // The ad hook runs first. Preserve GONE and the host's latest request.
                    hidden.requestedVisibility = (Integer) chain.getArg(0);
                    hide = hidden.owner.get() != null && hidden.requestedVisibility == View.VISIBLE;
                }
            }
            return hide ? chain.proceed(new Object[] {View.INVISIBLE}) : chain.proceed();
        });

        for (String method : new String[] {"addView", "removeView", "removeViewAt",
                "removeViews", "removeAllViews", "removeViewInLayout",
                "removeViewsInLayout", "removeAllViewsInLayout"}) {
            Hooks.all(ViewGroup.class, method, "controls", Hooks.after(chain -> {
                if (!ModuleSettings.isHidePlayerControlsEnabled()
                        || Boolean.TRUE.equals(APPLYING.get())) {
                    return;
                }
                Screen screen = screenFor((View) chain.getThisObject());
                if (screen != null) {
                    // Restore a recycled branch before it moves to a different page.
                    if (method.startsWith("remove")) {
                        screen.restoreDetached();
                    }
                    screen.requestRefresh();
                }
            }));
        }

        Hooks.all(View.class, "setTag", "controls", Hooks.after(chain -> {
            if (ModuleSettings.isHidePlayerControlsEnabled()) {
                Screen screen = screenFor((View) chain.getThisObject());
                if (screen != null) {
                    screen.requestRefresh();
                }
            }
        }));

        Hooks.all(Activity.class, "setContentView", "controls", Hooks.after(chain -> {
            Activity activity = (Activity) chain.getThisObject();
            synchronized (LOCK) {
                Screen existing = SCREENS.get(activity);
                if (existing == null || !existing.active) {
                    return;
                }
            }
            onActivityResumed(activity);
        }));
    }

    static void onActivityResumed(Activity activity) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> onActivityResumed(activity));
            return;
        }
        for (Screen screen : screenSnapshot()) {
            if (screen.activity.get() != activity) {
                screen.deactivate();
            }
        }
        if (!HongguoLspModule.isEpisodeActivity(activity) || activity.isFinishing()) {
            return;
        }

        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) {
            return;
        }
        Screen screen;
        synchronized (LOCK) {
            screen = SCREENS.get(activity);
        }
        if (screen != null && screen.root.get() != content) {
            screen.dispose();
            screen = null;
        }
        if (screen == null) {
            screen = new Screen(activity, (ViewGroup) content);
            synchronized (LOCK) {
                SCREENS.put(activity, screen);
                ROOTS.put(content, new WeakReference<>(screen));
            }
            screen.attach();
        }
        screen.active = true;
        if (ModuleSettings.isHidePlayerControlsEnabled()) {
            screen.requestRefresh();
        } else {
            screen.resetControls();
        }
    }

    static void onActivityPaused(Activity activity) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> onActivityPaused(activity));
            return;
        }
        Screen screen;
        synchronized (LOCK) {
            screen = SCREENS.get(activity);
        }
        if (screen != null) {
            screen.deactivate();
        }
    }

    static void onPlaybackChanged() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(PlayerControlsController::onPlaybackChanged);
            return;
        }
        for (Screen screen : screenSnapshot()) {
            if (screen.active) {
                screen.requestRefresh();
            }
        }
    }

    static void onManualToggle(Object adapter) {
        for (Screen screen : screenSnapshot()) {
            if (screen.active && (screen.hidden || screen.fill.isApplied() || screen.immersive.isApplied())
                    && screen.adapter.get() == adapter
                    && screen.policy.canPause(EpisodePlayback.playingVideoId(adapter),
                            SystemClock.uptimeMillis())) {
                screen.resetControls();
                screen.requestRefresh();
                return;
            }
        }
    }

    static void onActivityDestroyed(Activity activity) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> onActivityDestroyed(activity));
            return;
        }
        Screen screen;
        synchronized (LOCK) {
            screen = SCREENS.remove(activity);
        }
        if (screen != null) {
            screen.dispose();
        }
    }

    private static void onSettingsChanged() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(PlayerControlsController::onSettingsChanged);
            return;
        }
        for (Screen screen : screenSnapshot()) {
            if (ModuleSettings.isHidePlayerControlsEnabled() && screen.active) {
                screen.requestRefresh();
            } else {
                screen.resetControls();
            }
        }
    }

    private static List<Screen> screenSnapshot() {
        synchronized (LOCK) {
            return new ArrayList<>(SCREENS.values());
        }
    }

    private static Screen screenFor(View view) {
        synchronized (LOCK) {
            View node = view;
            while (node != null) {
                WeakReference<Screen> reference = ROOTS.get(node);
                if (reference != null) {
                    return reference.get();
                }
                ViewParent parent = node.getParent();
                node = parent instanceof View ? (View) parent : null;
            }
        }
        return null;
    }

    private static boolean belongsTo(View root, View view) {
        View node = view;
        while (node != null) {
            if (node == root) {
                return true;
            }
            ViewParent parent = node.getParent();
            node = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    private static void setVisibility(View view, int visibility) {
        if (view.getVisibility() == visibility) {
            return;
        }
        Boolean previous = APPLYING.get();
        APPLYING.set(true);
        try {
            DiagnosticLog.controlVisibility(view, visibility);
            // Other hooks, including the independent ad blocker, still run here.
            view.setVisibility(visibility);
        } finally {
            if (previous == null) {
                APPLYING.remove();
            } else {
                APPLYING.set(previous);
            }
        }
    }

    private static final class HiddenView {
        final WeakReference<Screen> owner;
        int requestedVisibility;

        HiddenView(Screen screen, int visibility) {
            owner = new WeakReference<>(screen);
            requestedVisibility = visibility;
        }
    }

    private static final class Screen implements ViewTreeObserver.OnGlobalLayoutListener,
            ViewTreeObserver.OnPreDrawListener {
        final WeakReference<Activity> activity;
        final WeakReference<ViewGroup> root;
        final PlayerControlsPolicy policy = new PlayerControlsPolicy();
        final LandscapeFill fill = new LandscapeFill();
        final LandscapeWindow immersive = new LandscapeWindow();
        final Runnable hideTimer = this::requestRefresh;
        WeakReference<Object> adapter = new WeakReference<>(null);
        long scheduledAt;
        boolean hidden;
        boolean active;
        volatile boolean dirty = true;
        boolean disposed;

        Screen(Activity activity, ViewGroup root) {
            this.activity = new WeakReference<>(activity);
            this.root = new WeakReference<>(root);
        }

        void attach() {
            ViewGroup content = root.get();
            if (content != null) {
                content.getViewTreeObserver().addOnGlobalLayoutListener(this);
                content.getViewTreeObserver().addOnPreDrawListener(this);
            }
        }

        void requestRefresh() {
            dirty = true;
            if (Looper.myLooper() != Looper.getMainLooper()) {
                MAIN.post(this::requestRefresh);
                return;
            }
            ViewGroup content = root.get();
            if (content != null && !disposed && active) {
                content.postInvalidateOnAnimation();
            }
        }

        @Override
        public void onGlobalLayout() {
            dirty = true;
        }

        @Override
        public boolean onPreDraw() {
            if (dirty && active && !disposed) {
                dirty = false;
                refresh();
            }
            return true;
        }

        void refresh() {
            Activity owner = activity.get();
            ViewGroup content = root.get();
            if (!active || owner == null || owner.isFinishing() || content == null
                    || !HongguoLspModule.isEpisodeActivity(owner)
                    || !ModuleSettings.isHidePlayerControlsEnabled()) {
                resetControls();
                return;
            }

            Object current = EpisodePlayback.visibleAdapter(content);
            if (current != adapter.get()) {
                resetControls();
                adapter = new WeakReference<>(current);
            }
            long now = SystemClock.uptimeMillis();
            String playingId = EpisodePlayback.playingVideoId(current);
            long hideAt = policy.update(playingId, now);
            if (scheduledAt != hideAt) {
                MAIN.removeCallbacks(hideTimer);
                scheduledAt = hideAt;
                if (hideAt > now) {
                    MAIN.postAtTime(hideTimer, hideAt);
                }
            }
            if (hideAt == 0 || now < hideAt) {
                restoreAll();
                return;
            }

            Set<View> desired = RenderPathPolicy.branchesToHide(content, VIEW_TREE);
            hidden = !desired.isEmpty();
            // This also restores old overlays when a render moves into their recycled branch.
            restoreExcept(desired, false);
            for (View view : desired) {
                HiddenView hidden;
                synchronized (LOCK) {
                    hidden = HIDDEN.get(view);
                    if (hidden == null || hidden.owner.get() != this) {
                        hidden = new HiddenView(this, hidden == null
                                ? view.getVisibility() : hidden.requestedVisibility);
                        HIDDEN.put(view, hidden);
                    }
                }
                setVisibility(view, hidden.requestedVisibility == View.GONE
                        ? View.GONE : View.INVISIBLE);
            }
            immersive.update(owner, true);
            fill.update(owner, current, playingId, true);
        }

        void restoreDetached() {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                MAIN.post(this::restoreDetached);
                return;
            }
            restoreExcept(Collections.emptySet(), true);
        }

        void deactivate() {
            active = false;
            resetControls();
        }

        void resetControls() {
            if (scheduledAt != 0) {
                MAIN.removeCallbacks(hideTimer);
                scheduledAt = 0;
            }
            policy.reset();
            adapter.clear();
            restoreAll();
        }

        void restoreAll() {
            fill.clear();
            immersive.clear();
            if (hidden) {
                hidden = false;
                restoreExcept(Collections.emptySet(), false);
            }
        }

        void restoreExcept(Set<View> desired, boolean detachedOnly) {
            ViewGroup content = root.get();
            List<View> views = new ArrayList<>();
            List<Integer> visibility = new ArrayList<>();
            synchronized (LOCK) {
                java.util.Iterator<Map.Entry<View, HiddenView>> iterator =
                        HIDDEN.entrySet().iterator();
                while (iterator.hasNext()) {
                    Map.Entry<View, HiddenView> entry = iterator.next();
                    View view = entry.getKey();
                    HiddenView hidden = entry.getValue();
                    if (hidden.owner.get() != this) {
                        continue;
                    }
                    boolean detached = content == null || !belongsTo(content, view);
                    if (detached || (!detachedOnly && !desired.contains(view))) {
                        views.add(view);
                        visibility.add(hidden.requestedVisibility);
                        iterator.remove();
                    }
                }
            }
            for (int index = 0; index < views.size(); index++) {
                setVisibility(views.get(index), visibility.get(index));
            }
        }

        void dispose() {
            disposed = true;
            deactivate();
            ViewGroup content = root.get();
            if (content != null) {
                ViewTreeObserver observer = content.getViewTreeObserver();
                if (observer.isAlive()) {
                    observer.removeOnGlobalLayoutListener(this);
                    observer.removeOnPreDrawListener(this);
                }
                synchronized (LOCK) {
                    ROOTS.remove(content);
                }
            }
        }
    }
}
