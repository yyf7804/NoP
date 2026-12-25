package dev.nop.hongguolsp;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Selects overlay branches only after discovering every render path in a screen. */
final class RenderPathPolicy {
    interface Tree<T> {
        List<T> childrenOf(T node);

        boolean isRender(T node);

        default boolean isGestureLayer(T node) {
            return false;
        }

        default boolean isNavigation(T node) {
            return false;
        }
    }

    private RenderPathPolicy() {
    }

    static <T> Set<T> branchesToHide(T root, Tree<T> tree) {
        Set<T> hidden = identitySet();
        if (root == null) {
            return hidden;
        }

        Map<T, T> parents = new IdentityHashMap<>();
        List<T> renders = new ArrayList<>();
        Deque<T> pending = new ArrayDeque<>();
        pending.add(root);
        parents.put(root, null);
        while (!pending.isEmpty()) {
            T node = pending.removeLast();
            if (tree.isRender(node)) {
                renders.add(node);
            }
            for (T child : tree.childrenOf(node)) {
                if (!parents.containsKey(child)) {
                    parents.put(child, node);
                    pending.add(child);
                }
            }
        }

        // Empty/loading pages must remain visible until an actual render surface is known.
        if (renders.isEmpty()) {
            return hidden;
        }
        Set<T> protectedPath = identitySet();
        for (T render : renders) {
            T node = render;
            while (node != null && protectedPath.add(node)) {
                node = parents.get(node);
            }
        }

        pending.add(root);
        while (!pending.isEmpty()) {
            T node = pending.removeLast();
            // A rendering node itself is opaque to this policy, even if a future SDK
            // implements it as a group rather than a SurfaceView/TextureView leaf.
            if (tree.isRender(node)) {
                continue;
            }
            for (T child : tree.childrenOf(node)) {
                // The transparent gesture receiver is a sibling of the video container.
                // Preserve its hit area, but still suppress any visual children it hosts.
                if (protectedPath.contains(child) || tree.isGestureLayer(child)) {
                    pending.add(child);
                } else if (!tree.isNavigation(node)) {
                    hidden.add(child);
                }
                // A pager/recycler on a real render path also owns uninitialized
                // adjacent pages. Leave such pages fully visible so visibility-based
                // surface creation can run when the user navigates to them.
            }
        }
        return hidden;
    }

    private static <T> Set<T> identitySet() {
        return Collections.newSetFromMap(new IdentityHashMap<T, Boolean>());
    }
}
