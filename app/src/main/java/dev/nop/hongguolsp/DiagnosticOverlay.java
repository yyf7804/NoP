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
    private static WeakReference<Activity> sampleOwner = new WeakReference<>(null);
    private static WeakReference<Activity> episodeOwner = new WeakReference<>(null);
    private static WeakReference<TextView> button = new WeakReference<>(null);
    private static int tick;
    private static boolean episodeSession;
    private static final Runnable SAMPLE = new Runnable() {
        @Override
        public void run() {
            Activity activity = sampleOwner.get();
            if (activity == null || activity.isDestroyed() || !episodeSession) {
                return;
            }
            // Check at dispatch: the activity may have paused after this tick was queued.
            if (foreground.get() == activity) {
                DiagnosticLog.capture(activity, tick++ % 2 == 0);
            } else {
                DiagnosticLog.captureBackground(activity);
            }
            MAIN.postDelayed(this, 1000);
        }
    };

    private DiagnosticOverlay() {
    }

    static void onResumed(Activity activity) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> onResumed(activity));
            return;
        }
        foreground = new WeakReference<>(activity);
        if (HongguoLspModule.isEpisodeActivity(activity)) {
            episodeSession = true;
            episodeOwner = new WeakReference<>(activity);
        } else if (activity.getClass().getName().equals(
                "com.dragon.read.pages.main.MainFragmentActivity") || episodeOwner.get() == null
                || episodeOwner.get().isFinishing() || episodeOwner.get().isDestroyed()) {
            episodeSession = false;
        }
        sampleOwner = new WeakReference<>(activity);
        DiagnosticLog.event("activity", "resume " + DiagnosticLog.identity(activity));
        // The settings page can export this session even when the shortcut is hidden.
        MAIN.removeCallbacks(SAMPLE);
        if (episodeSession) {
            tick = 0;
            MAIN.post(SAMPLE);
        }
        refreshButton();
    }

    static void onPaused(Activity activity) {
        DiagnosticLog.event("activity", "pause/stop " + DiagnosticLog.identity(activity));
        if (foreground.get() == activity) {
            foreground.clear();
            removeButton();
        }
        // Keep sampling the stopped episode. Its next player may wait for a Surface.
    }

    static void onDestroyed(Activity activity) {
        LogExport.onActivityDestroyed(activity);
        if (foreground.get() == activity) {
            foreground.clear();
            removeButton();
        }
        if (sampleOwner.get() == activity) {
            sampleOwner.clear();
            MAIN.removeCallbacks(SAMPLE);
        }
        if (episodeOwner.get() == activity) {
            episodeOwner.clear();
            episodeSession = false;
            removeButton();
            MAIN.removeCallbacks(SAMPLE);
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
