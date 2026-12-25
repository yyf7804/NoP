package dev.nop.hongguolsp;

import android.app.Activity;
import android.content.res.Configuration;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import java.lang.ref.WeakReference;

/** A reversible immersive window used only while a landscape episode has hidden controls. */
final class LandscapeWindow {
    private static final int LAYOUT = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
    private static final int LEGACY_HIDE = View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
    private WeakReference<Window> window = new WeakReference<>(null);
    private int addedUi;
    private int forceNotFullscreen;
    private int originalCutout;
    private int appliedCutout;
    private int originalFit;
    private int appliedFit;
    private int visibleBars;
    private int originalBehavior;
    private int appliedHiddenUi;
    private int appliedFullscreen;
    private boolean modern;

    void update(Activity activity, boolean hide) {
        if (!hide || activity == null || activity.isFinishing() || activity.isDestroyed()
                || activity.getResources().getConfiguration().orientation
                        != Configuration.ORIENTATION_LANDSCAPE) {
            clear();
            return;
        }
        Window next = activity.getWindow();
        if (next == null || window.get() == next) {
            return;
        }
        clear();
        window = new WeakReference<>(next);
        View decor = next.getDecorView();
        WindowManager.LayoutParams attrs = next.getAttributes();
        forceNotFullscreen = attrs.flags & WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN;
        attrs.flags &= ~WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN;
        if (Build.VERSION.SDK_INT >= 28) {
            originalCutout = attrs.layoutInDisplayCutoutMode;
            appliedCutout = Build.VERSION.SDK_INT >= 30
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            attrs.layoutInDisplayCutoutMode = appliedCutout;
        }

        WindowInsetsController controller = Build.VERSION.SDK_INT >= 30
                ? next.getInsetsController() : null;
        modern = controller != null;
        if (modern && Build.VERSION.SDK_INT >= 30) {
            int bars = WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars();
            WindowInsets insets = decor.getRootWindowInsets();
            // Without insets the legacy visibility bits still describe the prior intent.
            int ui = decor.getSystemUiVisibility();
            visibleBars = insets == null ? 0
                    : (insets.isVisible(WindowInsets.Type.statusBars()) ? WindowInsets.Type.statusBars() : 0)
                    | (insets.isVisible(WindowInsets.Type.navigationBars()) ? WindowInsets.Type.navigationBars() : 0);
            if (insets == null) {
                if ((ui & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0
                        && (attrs.flags & WindowManager.LayoutParams.FLAG_FULLSCREEN) == 0) {
                    visibleBars |= WindowInsets.Type.statusBars();
                }
                if ((ui & View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) == 0) {
                    visibleBars |= WindowInsets.Type.navigationBars();
                }
            }
            originalFit = attrs.getFitInsetsTypes();
            appliedFit = originalFit & ~bars;
            attrs.setFitInsetsTypes(appliedFit);
            originalBehavior = controller.getSystemBarsBehavior();
        }
        next.setAttributes(attrs);
        int oldUi = decor.getSystemUiVisibility();
        int desired = LAYOUT | (modern ? 0 : LEGACY_HIDE);
        addedUi = desired & ~oldUi;
        decor.setSystemUiVisibility(oldUi | desired);
        if (modern && Build.VERSION.SDK_INT >= 30) {
            controller.setSystemBarsBehavior(
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
        }
        appliedHiddenUi = decor.getSystemUiVisibility()
                & (View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
        appliedFullscreen = next.getAttributes().flags & WindowManager.LayoutParams.FLAG_FULLSCREEN;
        decor.requestApplyInsets();
    }

    boolean isApplied() {
        return window.get() != null;
    }

    void clear() {
        Window current = window.get();
        window.clear();
        if (current == null) {
            return;
        }
        View decor = current.getDecorView();
        WindowManager.LayoutParams attrs = current.getAttributes();
        int hostHiddenUi = decor.getSystemUiVisibility() & ~appliedHiddenUi;
        boolean hostFullscreen = (attrs.flags & WindowManager.LayoutParams.FLAG_FULLSCREEN) != 0
                && appliedFullscreen == 0;
        // Leave independently changed host attributes intact.
        if ((attrs.flags & WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN) == 0) {
            attrs.flags |= forceNotFullscreen;
        }
        if (Build.VERSION.SDK_INT >= 28 && attrs.layoutInDisplayCutoutMode == appliedCutout) {
            attrs.layoutInDisplayCutoutMode = originalCutout;
        }
        if (modern && Build.VERSION.SDK_INT >= 30 && attrs.getFitInsetsTypes() == appliedFit) {
            attrs.setFitInsetsTypes(originalFit);
        }
        current.setAttributes(attrs);
        decor.setSystemUiVisibility(decor.getSystemUiVisibility() & ~addedUi);
        if (modern && Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = current.getInsetsController();
            if (controller != null) {
                if (controller.getSystemBarsBehavior()
                        == WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE) {
                    controller.setSystemBarsBehavior(originalBehavior);
                }
                int show = visibleBars;
                if ((hostHiddenUi & View.SYSTEM_UI_FLAG_FULLSCREEN) != 0 || hostFullscreen) {
                    show &= ~WindowInsets.Type.statusBars();
                }
                if ((hostHiddenUi & View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) != 0) {
                    show &= ~WindowInsets.Type.navigationBars();
                }
                if (show != 0) {
                    controller.show(show);
                }
            }
        }
        decor.requestApplyInsets();
    }
}
