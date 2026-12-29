package dev.nop.hongguolsp;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/** A small in-app export button outside the content tree hidden by the controls feature. */
final class DiagnosticOverlay {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static WeakReference<Activity> foreground = new WeakReference<>(null);
    private static WeakReference<Activity> episodeOwner = new WeakReference<>(null);
    private static WeakReference<TextView> button = new WeakReference<>(null);
    private static boolean episodeSession;

    private DiagnosticOverlay() {
    }

    static void onResumed(Activity activity) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> onResumed(activity));
            return;
        }
        boolean newlyResumed = foreground.get() != activity;
        foreground = new WeakReference<>(activity);
        boolean episode = HongguoLspModule.isEpisodeActivity(activity);
        if (episode) {
            episodeSession = true;
            episodeOwner = new WeakReference<>(activity);
        } else if (activity.getClass().getName().equals(
                "com.dragon.read.pages.main.MainFragmentActivity") || episodeOwner.get() == null
                || episodeOwner.get().isFinishing() || episodeOwner.get().isDestroyed()) {
            episodeSession = false;
        }
        DiagnosticLog.event("activity", "resume " + DiagnosticLog.identity(activity));
        // Playback hooks keep the recent-event log current without a sampling timer.
        // Full view trees are captured only when the user exports a report.
        if (episode && newlyResumed) {
            DiagnosticLog.capture(activity, false);
        }
        refreshButton();
    }

    static void onPaused(Activity activity) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> onPaused(activity));
            return;
        }
        DiagnosticLog.event("activity", "pause/stop " + DiagnosticLog.identity(activity));
        if (foreground.get() == activity) {
            foreground.clear();
            removeButton();
            if (episodeOwner.get() == activity) {
                DiagnosticLog.captureBackground(activity);
            }
        }
    }

    static void onDestroyed(Activity activity) {
        LogExport.onActivityDestroyed(activity);
        if (foreground.get() == activity) {
            foreground.clear();
            removeButton();
        }
        if (episodeOwner.get() == activity) {
            episodeOwner.clear();
            episodeSession = false;
            removeButton();
        }
    }

    static void refreshButton() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(DiagnosticOverlay::refreshButton);
            return;
        }
        Activity activity = foreground.get();
        if (!ModuleSettings.isEpisodeLogButtonEnabled() || !episodeSession
                || activity == null || activity.isFinishing() || activity.isDestroyed()) {
            removeButton();
            return;
        }
        TextView existing = button.get();
        if (existing != null && existing.getContext() == activity && existing.getParent() != null) {
            existing.bringToFront();
            return;
        }
        removeButton();
        View decor = activity.getWindow().getDecorView();
        if (!(decor instanceof FrameLayout)) {
            return;
        }
        TextView log = new TextView(activity);
        log.setText("日志");
        log.setTextSize(12);
        log.setTextColor(Color.WHITE);
        log.setGravity(Gravity.CENTER);
        log.setContentDescription("导出 NoP 最近 10 秒日志");
        log.setPadding(dp(activity, 6), dp(activity, 4), dp(activity, 6), dp(activity, 4));
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xD91C2738);
        background.setCornerRadius(dp(activity, 24));
        log.setBackground(background);
        log.setElevation(dp(activity, 24));
        log.setOnClickListener(view -> {
            Activity owner = foreground.get();
            if (owner != null) {
                DiagnosticLog.export(owner);
            }
        });
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                dp(activity, 48), dp(activity, 48), Gravity.END | Gravity.CENTER_VERTICAL);
        params.rightMargin = dp(activity, 8);
        params.leftMargin = dp(activity, 8);
        ((FrameLayout) decor).addView(log, params);
        button = new WeakReference<>(log);
    }

    private static void removeButton() {
        TextView previous = button.get();
        button.clear();
        if (previous != null) {
            ViewParent parent = previous.getParent();
            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).removeView(previous);
            }
        }
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
