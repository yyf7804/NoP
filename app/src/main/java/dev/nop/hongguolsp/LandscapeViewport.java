package dev.nop.hongguolsp;

import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;

/** Removes the episode toolbar's reserved space from the selected video and touch area. */
final class LandscapeViewport {
    private static final String ROUND_FRAME =
            "com.dragon.read.component.shortvideo.impl.v2.view.holder.RoundFrameLayout";
    private static final String GESTURE_LAYER =
            "com.dragon.read.component.shortvideo.impl.shortserieslayer.speed.VideoGestureDetectLayout";

    private WeakReference<View> render = new WeakReference<>(null);
    private final Layer frame = new Layer();
    private final Layer gesture = new Layer();

    void update(View current) {
        if (current == null || !(current.getParent() instanceof ViewGroup parent)
                || !matches(parent, ROUND_FRAME)) {
            clear();
            return;
        }
        if (render.get() != current || frame.view.get() != parent) {
            clear();
            render = new WeakReference<>(current);
        }
        frame.update(parent, true);
        gesture.update(gestureSibling(parent), false);
    }

    boolean isApplied() {
        return frame.isApplied() || gesture.isApplied();
    }

    void clear() {
        render.clear();
        frame.clear();
        gesture.clear();
    }

    private static View gestureSibling(View frame) {
        if (frame.getParent() instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child != null && child != frame && matches(child, GESTURE_LAYER)) {
                    return child;
                }
            }
        }
        return null;
    }

    private static boolean matches(View view, String name) {
        for (Class<?> type = view.getClass(); type != null; type = type.getSuperclass()) {
            if (name.equals(type.getName())) {
                return true;
            }
        }
        return false;
    }

    private static final class Layer {
        private WeakReference<View> view = new WeakReference<>(null);
        private WeakReference<ViewGroup.LayoutParams> layout = new WeakReference<>(null);
        // A saved value equal to our target means this field needs no restoration.
        private int width = MATCH_PARENT;
        private int height = MATCH_PARENT;
        private int bottom;
        private boolean clipped;

        void update(View next, boolean removeCorners) {
            if (next == null || view.get() != next) {
                clear();
                if (next == null) {
                    return;
                }
                view = new WeakReference<>(next);
            }
            if (removeCorners && next.getClipToOutline()) {
                clipped = true;
                next.setClipToOutline(false);
            }
            ViewGroup.LayoutParams params = next.getLayoutParams();
            if (params == null) {
                resetLayout();
                return;
            }
            if (params != layout.get()) {
                // A rebind can replace the entire LayoutParams object.
                resetLayout();
                layout = new WeakReference<>(params);
            }
            // The host also rewrites individual fields in place when binding episodes.
            boolean changed = false;
            if (params.width != MATCH_PARENT) {
                width = params.width;
                params.width = MATCH_PARENT;
                changed = true;
            }
            if (params.height != MATCH_PARENT) {
                height = params.height;
                params.height = MATCH_PARENT;
                changed = true;
            }
            if (params instanceof ViewGroup.MarginLayoutParams margins) {
                if (margins.bottomMargin > 0) {
                    bottom = margins.bottomMargin;
                    margins.bottomMargin = 0;
                    changed = true;
                } else if (margins.bottomMargin < 0) {
                    bottom = 0;
                }
            }
            if (changed) {
                next.requestLayout();
            }
        }

        boolean isApplied() {
            return clipped || width != MATCH_PARENT || height != MATCH_PARENT || bottom > 0;
        }

        void clear() {
            View previous = view.get();
            ViewGroup.LayoutParams params = layout.get();
            if (previous != null) {
                if (clipped && !previous.getClipToOutline()) {
                    previous.setClipToOutline(true);
                }
                if (params != null && previous.getLayoutParams() == params) {
                    boolean changed = false;
                    if (width != MATCH_PARENT && params.width == MATCH_PARENT) {
                        params.width = width;
                        changed = true;
                    }
                    if (height != MATCH_PARENT && params.height == MATCH_PARENT) {
                        params.height = height;
                        changed = true;
                    }
                    if (bottom > 0 && params instanceof ViewGroup.MarginLayoutParams margins
                            && margins.bottomMargin == 0) {
                        margins.bottomMargin = bottom;
                        changed = true;
                    }
                    if (changed) {
                        previous.requestLayout();
                    }
                }
            }
            view.clear();
            clipped = false;
            resetLayout();
        }

        private void resetLayout() {
            layout.clear();
            width = MATCH_PARENT;
            height = MATCH_PARENT;
            bottom = 0;
        }
    }
}
