package dev.nop.hongguolsp;

import android.app.Activity;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.regex.Pattern;

/** Bounded in-memory diagnostics. Never reads user text, URLs, IDs, credentials or media. */
final class DiagnosticLog {
    private static final long WINDOW_MS = 10_000;
    private static final Pattern OBFUSCATED = Pattern.compile("[a-z]{1,4}[0-9]{1,2}\\..+");
    private static final DiagnosticBuffer BUFFER = new DiagnosticBuffer(WINDOW_MS, 2000, 512 * 1024);
    private static final Set<Class<?>> INSTALLED =
            Collections.newSetFromMap(new WeakHashMap<Class<?>, Boolean>());
    private static final Map<Object, Long> PLAYERS = new WeakHashMap<>();
    private static final Map<Object, Long> AD_PLAYERS = new WeakHashMap<>();
    private static final Map<View, Long> AD_TIMES = new WeakHashMap<>();
    private static final Map<View, Long> AD_FINAL_TIMES = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> INSPECTING = new ThreadLocal<>();
    private static final ModuleSettings.ChangeListener SETTINGS = () -> {
        event("settings", settings());
        DiagnosticOverlay.refreshButton();
    };
    private static boolean initialized;
    private static String processName = "";

    private DiagnosticLog() {
    }

    static void event(String category, String detail) {
        BUFFER.add(SystemClock.elapsedRealtime(), category, detail);
    }

    static synchronized void install(ClassLoader loader, String process) {
        processName = process;
        if (!initialized) {
            initialized = true;
            ModuleSettings.addChangeListener(SETTINGS);
            LogExport.install();
            installViewEvents();
        }
        for (PlaybackHost.Profile profile : PlaybackHost.available(loader)) {
            List<String> methods = new ArrayList<>();
            Collections.addAll(methods, profile.state, "onCompletion", "onRenderStart", "onError",
                    "onBufferStart", "onBufferEnd", "pause", "stop", "release",
                    profile.setWithoutSurface, "setRadioMode");
            Collections.addAll(methods, profile.starts);
            hook(loader, profile.playerClass, methods.toArray(new String[0]), true);
            String[] events = profile == PlaybackHost.LEGACY
                    ? new String[] {"e2", profile.next, profile.selected, "G0", "M4", "O0"}
                    : new String[] {profile.next, profile.selected};
            for (Class<?> adapter : profile.adapters(loader)) {
                hook(loader, adapter.getName(), events, false);
            }
        }
        hook(loader, "com.ss.ttvideoengine.TTVideoEngine",
                new String[] {"play", "pause", "stop", "release"}, false);
        hook(loader, "com.bytedance.android.ad.sdk.impl.video.AdVideoViewNG",
                new String[] {"play", "pause", "stop", "release"}, false);
        for (String name : new String[] {
                "com.ss.android.excitingvideo.interstitial.j",
                "com.ss.android.excitingvideo.u"}) {
            hook(loader, name, new String[] {"show", "hide", "release"}, false);
        }
        hook(loader, "com.dragon.read.ad.onestop.shortseries.ui.ShortSeriesAdOneStopView",
                new String[] {"onAttachedToWindow", "onDetachedFromWindow"}, false);
    }

    private static void hook(ClassLoader loader, String name, String[] methods, boolean player) {
        Class<?> type = HostReflection.findClassIfExists(name, loader);
        if (type == null || !INSTALLED.add(type)) {
            return;
        }
        for (String method : methods) {
            try {
                Hooks.all(type, method, "diagnostics", 200, chain -> {
                    if (Boolean.TRUE.equals(INSPECTING.get())) {
                        return chain.proceed();
                    }
                    Object receiver = chain.getThisObject();
                    if (player) {
                        synchronized (PLAYERS) {
                            PLAYERS.put(receiver, SystemClock.elapsedRealtime());
                        }
                    } else if (name.endsWith(".AdVideoViewNG")) {
                        synchronized (AD_PLAYERS) {
                            AD_PLAYERS.put(receiver, SystemClock.elapsedRealtime());
                        }
                    }
                    event("call", identity(receiver) + "." + method
                            + arguments(chain.getArgs()) + caller());
                    Object result;
                    try {
                        result = chain.proceed();
                    } catch (Throwable error) {
                        event("call-error", identity(receiver) + "." + method + " "
                                + error.getClass().getName());
                        throw error;
                    }
                    if (player) {
                        playerState(receiver, method, PlaybackHost.player(receiver));
                    } else if (name.endsWith(".AdVideoViewNG")) {
                        adPlayerState(receiver, method);
                    } else if (name.contains(".adapter.") || name.contains(".fullscreen.")) {
                        adapterState(receiver, method);
                    }
                    return result;
                });
            } catch (Throwable error) {
                event("hook-unavailable", name + "." + method + " " + error.getClass().getName());
            }
        }
    }

    private static String arguments(List<Object> args) {
        StringBuilder out = new StringBuilder("(");
        for (int index = 0; index < Math.min(args.size(), 6); index++) {
            if (index > 0) {
                out.append(", ");
            }
            Object arg = args.get(index);
            if (arg == null || arg instanceof Boolean || arg instanceof Number) {
                out.append(arg);
            } else if (arg instanceof CharSequence) {
                out.append("<text omitted>");
            } else {
                out.append(identity(arg));
                if ("com.ss.ttvideoengine.utils.Error".equals(arg.getClass().getName())) {
                    out.append("{code=").append(scalar(field(arg, "code")))
                            .append(",internalCode=").append(scalar(field(arg, "internalCode"))).append('}');
                }
            }
        }
        return out.append(')').toString();
    }

    private static void installViewEvents() {
        Hooks.all(ViewGroup.class, "addView", "diagnostics", Hooks.after(chain -> {
            if (chain.getArg(0) instanceof View child && interesting(child)) {
                event("view-added", viewState(child) + " parent=" + identity(chain.getThisObject()));
            }
        }));
        Hooks.all(View.class, "setVisibility", "diagnostics", 1000, chain -> {
            View view = (View) chain.getThisObject();
            if (!interesting(view)) {
                return chain.proceed();
            }
            int requested = (Integer) chain.getArg(0);
            Object result = chain.proceed();
            adView(view, "visibility-result", requested);
            return result;
        });
    }

    static void adView(View view, String reason, int requested) {
        long now = SystemClock.elapsedRealtime();
        Map<View, Long> times = "visibility-result".equals(reason) ? AD_FINAL_TIMES : AD_TIMES;
        synchronized (times) {
            Long previous = times.get(view);
            if (previous != null && now - previous < 250) {
                return;
            }
            times.put(view, now);
        }
        try {
            event("ad-view", reason + " requested=" + requested + " " + viewState(view) + caller());
        } catch (Throwable error) {
            event("ad-view-error", error.getClass().getName());
        }
    }

    static void controlVisibility(View view, int requested) {
        event("controls-view", "NoP-controls target=" + requested + " " + viewState(view));
    }

    static boolean interesting(View view) {
        String name = view.getClass().getName().toLowerCase(Locale.ROOT);
        return name.contains(".ad.") || name.contains(".ads.") || name.contains(".ttadsdk.")
                || name.contains("advideo") || name.contains("adview") || name.contains("reward")
                || name.contains("inspire") || name.contains("splash")
                || adResource(resourceName(view))
                || view instanceof SurfaceView || view instanceof TextureView;
    }

    private static boolean adResource(String id) {
        return id.startsWith("ad_") || id.endsWith("_ad") || id.contains("_ad_")
                || id.contains("advert") || id.contains("reward") || id.contains("inspire")
                || id.contains("splash") || id.contains("banner") || id.contains("promotion");
    }

    static String identity(Object object) {
        return object == null ? "null" : object.getClass().getName() + "#"
                + Integer.toHexString(System.identityHashCode(object));
    }

    static String caller() {
        StringBuilder out = new StringBuilder(" caller=");
        int count = 0;
        for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
            String name = frame.getClassName();
            if (name.startsWith("com.dragon.") || name.startsWith("com.bytedance.")
                    || name.startsWith("com.ss.") || OBFUSCATED.matcher(name).matches()) {
                if (count++ > 0) {
                    out.append(" <- ");
                }
                out.append(name).append('.').append(frame.getMethodName());
                if (count == 6) {
                    break;
                }
            }
        }
        return out.toString();
    }

    private static String resourceName(View view) {
        if (view.getId() == View.NO_ID) {
            return "-";
        }
        try {
            return view.getResources().getResourceEntryName(view.getId());
        } catch (RuntimeException ignored) {
            return "0x" + Integer.toHexString(view.getId());
        }
    }

    private static String viewState(View view) {
        String state = identity(view) + " id=" + resourceName(view) + " vis=" + view.getVisibility()
                + " windowVis=" + view.getWindowVisibility()
                + " shown=" + view.isShown() + " alpha=" + view.getAlpha()
                + " size=" + view.getWidth() + "x" + view.getHeight()
                + " xy=" + view.getLeft() + "," + view.getTop()
                + " attached=" + view.isAttachedToWindow();
        if ("VIDEO_VIEW_TAG".equals(view.getTag())) {
            state += " tag=VIDEO_VIEW_TAG";
        }
        if (view instanceof SurfaceView) {
            state += " surfaceValid=" + ((SurfaceView) view).getHolder().getSurface().isValid();
        } else if (view instanceof TextureView) {
            state += " textureAvailable=" + ((TextureView) view).isAvailable();
        }
        return state;
    }

    private static void playerState(Object player, String reason, PlaybackHost.Profile profile) {
        INSPECTING.set(true);
        try {
            Object task = field(player, "f");
            Object engine = field(player, "h");
            event("player", reason + " " + identity(player) + " engine=" + identity(engine)
                    + " state=" + scalar(call(player, profile.getState))
                    + " playing=" + scalar(call(player, "isPlaying"))
                    + " posMs=" + scalar(call(player, "getCurrentPlaybackTime"))
                    + " durationMs=" + scalar(call(player, "getDuration"))
                    + " withoutSurface=" + scalar(field(player, profile.withoutSurface))
                    + " taskWithoutSurface=" + scalar(field(task, "i"))
                    + " pendingPlay=" + (field(task, "d") != null)
                    + " pendingResume=" + (field(task, "e") != null)
                    + " radioOption480=" + scalar(call(engine, "getIntOption", 480))
                    + " engineState=" + scalar(call(engine, "getPlaybackState")));
        } finally {
            INSPECTING.remove();
        }
    }

    private static void adPlayerState(Object player, String reason) {
        event("ad-player", reason + " " + identity(player)
                + " playing=" + scalar(call(player, "isVideoPlaying"))
                + " paused=" + scalar(call(player, "isVideoPause"))
                + " complete=" + scalar(call(player, "isVideoComplete"))
                + " volume=" + scalar(call(player, "getVolume"))
                + (player instanceof View ? " " + viewState((View) player) : ""));
    }

    private static void adapterState(Object adapter, String reason) {
        INSPECTING.set(true);
        try {
            PlaybackHost.Profile profile = PlaybackHost.adapter(adapter);
            Object pager = field(adapter, "k");
            Object position = field(adapter, profile.position);
            Object data = position instanceof Integer ? call(adapter, "getData", position) : null;
            event("adapter", reason + " " + identity(adapter) + " selected=" + scalar(position)
                    + " pager=" + scalar(call(pager, "getCurrentItem"))
                    + " dataType=" + identity(data)
                    + " player=" + identity(EpisodePlayback.initializedPlayer(adapter))
                    + " itemViewType=" + scalar(position instanceof Integer
                            ? call(adapter, "getItemViewType", position) : null)
                    + " holder=" + identity(call(adapter, profile.holder))
                    + " background=" + scalar(field(adapter, profile.background)));
        } finally {
            INSPECTING.remove();
        }
    }

    private static List<Object> samplePlayers(Map<Object, Long> players, String playingMethod) {
        Map<Object, Long> recent = new IdentityHashMap<>();
        synchronized (players) {
            recent.putAll(players);
        }
        List<Object> ordered = new ArrayList<>(recent.keySet());
        Collections.sort(ordered, (left, right) -> Long.compare(recent.get(right), recent.get(left)));
        List<Object> active = new ArrayList<>();
        List<Object> idle = new ArrayList<>();
        for (int index = 0; index < Math.min(ordered.size(), 32); index++) {
            Object player = ordered.get(index);
            (Boolean.TRUE.equals(call(player, playingMethod)) ? active : idle).add(player);
        }
        active.addAll(idle);
        return active.subList(0, Math.min(active.size(), 8));
    }

    private static String scalar(Object value) {
        return value instanceof Number || value instanceof Boolean ? value.toString() : "?";
    }

    private static Object field(Object target, String name) {
        if (target == null) {
            return null;
        }
        try {
            return HostReflection.getObjectField(target, name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object call(Object target, String method, Object... args) {
        if (target == null) {
            return null;
        }
        try {
            return HostReflection.callMethod(target, method, args);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void screen(Activity activity) {
        event("screen", identity(activity) + " focus=" + activity.hasWindowFocus()
                + " finishing=" + activity.isFinishing()
                + " backgroundEpisode=" + (HongguoLspModule.backgroundEpisode() == activity));
    }

    // During a pause, sample only the bound adapter and its existing current player.
    // Playback changes still arrive through the hooks, without polling the video engine.
    static void captureBackground(Activity activity) {
        if (activity == null || Looper.myLooper() != Looper.getMainLooper()) {
            return;
        }
        try {
            screen(activity);
            for (Object adapter : EpisodePlayback.diagnosticAdapters(activity)) {
                PlaybackHost.Profile profile = PlaybackHost.adapter(adapter);
                Object player = EpisodePlayback.initializedPlayer(adapter);
                Object task = field(player, "f");
                event("adapter", "sample-background " + identity(adapter)
                        + " selected=" + scalar(field(adapter, profile.position))
                        + " background=" + scalar(field(adapter, profile.background))
                        + " player=" + identity(player)
                        + " withoutSurface=" + scalar(field(player, profile.withoutSurface))
                        + " taskWithoutSurface=" + scalar(field(task, "i"))
                        + " pendingPlay=" + (field(task, "d") != null)
                        + " pendingResume=" + (field(task, "e") != null));
            }
        } catch (Throwable error) {
            event("capture-error", error.getClass().getName());
        }
    }

    static void capture(Activity activity, boolean tree) {
        if (activity == null || Looper.myLooper() != Looper.getMainLooper()) {
            return;
        }
        try {
            screen(activity);
            for (Object adapter : EpisodePlayback.diagnosticAdapters(activity)) {
                adapterState(adapter, "sample-selected");
                Object selected = EpisodePlayback.initializedPlayer(adapter);
                if (selected != null) {
                    playerState(selected, "selected", PlaybackHost.adapter(adapter));
                }
            }
            for (Object player : samplePlayers(PLAYERS, "isPlaying")) {
                playerState(player, "sample", PlaybackHost.player(player));
            }
            for (Object player : samplePlayers(AD_PLAYERS, "isVideoPlaying")) {
                adPlayerState(player, "sample");
            }
            if (!tree || activity.getWindow() == null) {
                return;
            }
            Deque<View> nodes = new ArrayDeque<>();
            Deque<Integer> parents = new ArrayDeque<>();
            nodes.add(activity.getWindow().getDecorView());
            parents.add(-1);
            int count = 0;
            while (!nodes.isEmpty() && count < 220) {
                View view = nodes.removeFirst();
                int parent = parents.removeFirst();
                int index = count++;
                event("tree", "node=" + index + " parent=" + parent + " " + viewState(view));
                if (view instanceof ViewGroup) {
                    ViewGroup group = (ViewGroup) view;
                    int remaining = 220 - count - nodes.size();
                    for (int child = 0; child < Math.min(group.getChildCount(), remaining); child++) {
                        nodes.add(group.getChildAt(child));
                        parents.add(index);
                    }
                }
            }
            event("tree-end", "nodes=" + count + " limit=220");
        } catch (Throwable error) {
            event("capture-error", error.getClass().getName());
        }
    }

    static void export(Activity activity) {
        capture(activity, true);
        event("export", "manual snapshot before file picker");
        DiagnosticBuffer.Snapshot snapshot = BUFFER.snapshot(SystemClock.elapsedRealtime());
        StringBuilder report = new StringBuilder("NoP diagnostic log\nmodule=");
        report.append(BuildConfig.VERSION_NAME).append(" code=").append(BuildConfig.VERSION_CODE)
                .append("\nhost=").append(activity.getPackageName());
        try {
            PackageInfo info = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
            report.append(" version=").append(info.versionName).append(" code=").append(info.versionCode);
        } catch (Exception ignored) {
            report.append(" version=unknown");
        }
        report.append("\nandroidSdk=").append(Build.VERSION.SDK_INT)
                .append("\nprocess=").append(processName).append(" pid=").append(Process.myPid())
                .append("\ncaptured=").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z",
                        Locale.ROOT).format(new java.util.Date()))
                .append("\nwindowMs=").append(WINDOW_MS).append(" entries=").append(snapshot.entries.size())
                .append(" capacityDropsSinceClear=").append(snapshot.droppedEntries)
                .append(" spanMs=").append(snapshot.entries.isEmpty() ? 0
                        : snapshot.capturedAt - snapshot.entries.get(0).at)
                .append("\n").append(settings())
                .append("\nOnly module events and view/player metadata. No logcat, media, UI text or network data.")
                .append("\nOffsets are milliseconds before the export button was pressed.\n\n");
        for (DiagnosticBuffer.Entry entry : snapshot.entries) {
            report.append(entry.at - snapshot.capturedAt).append("ms [").append(entry.category)
                    .append("] ").append(entry.detail).append('\n');
        }
        LogExport.export(activity, report.toString());
    }

    private static String settings() {
        return "background=" + ModuleSettings.isBackgroundPlaybackEnabled()
                + " hideControls=" + ModuleSettings.isHidePlayerControlsEnabled()
                + " episodeLogButton=" + ModuleSettings.isEpisodeLogButtonEnabled();
    }
}
