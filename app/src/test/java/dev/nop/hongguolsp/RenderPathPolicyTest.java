package dev.nop.hongguolsp;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class RenderPathPolicyTest {
    private static final RenderPathPolicy.Tree<Node> TREE = new RenderPathPolicy.Tree<Node>() {
        @Override
        public List<Node> childrenOf(Node node) {
            return node.children;
        }

        @Override
        public boolean isRender(Node node) {
            return node.render;
        }

        @Override
        public boolean isGestureLayer(Node node) {
            return node.gesture;
        }

        @Override
        public boolean isNavigation(Node node) {
            return node.navigation;
        }
    };

    @Test
    public void loadingPageWithoutTaggedRenderKeepsEveryControlVisible() {
        Node root = node(false, gesture(), node(false), node(false, node(false)));
        assertTrue(RenderPathPolicy.branchesToHide(root, TREE).isEmpty());
    }

    @Test
    public void preservesNativeTapReceiverBesideVideoAndHidesVisualOverlays() {
        Node renderContainer = node(false, node(true));
        Node playButton = node(false);
        Node gestureLayer = gesture(playButton);
        Node progress = node(false);
        Node title = node(false);
        Node page = node(false, renderContainer, title, gestureLayer, progress);
        assertEquals(set(title, progress, playButton),
                RenderPathPolicy.branchesToHide(page, TREE));
    }

    @Test
    public void gestureLayerDoesNotCausePrematureHidingOfLoadingPage() {
        Node controls = node(false);
        Node current = node(false, node(true), gesture(), controls);
        Node loadingControls = node(false);
        Node loading = node(false, gesture(), loadingControls);
        Node pager = navigation(current, loading);
        assertEquals(set(controls), RenderPathPolicy.branchesToHide(pager, TREE));
        loading.children.add(node(true));
        assertEquals(set(controls, loadingControls), RenderPathPolicy.branchesToHide(pager, TREE));
    }

    @Test
    public void hidesTopChromeAndNestedControlsWhileKeepingPagerAndRenderAncestors() {
        Node render = node(true);
        Node seekBar = node(false);
        Node title = node(false);
        Node page = node(false, render, seekBar);
        Node pager = node(false, page);
        Node root = node(false, title, pager);
        assertEquals(set(title, seekBar), RenderPathPolicy.branchesToHide(root, TREE));
    }

    @Test
    public void keepsAllLoadedVideoPagesInsteadOfHidingAdjacentPlaybackSurfaces() {
        Node firstControls = node(false);
        Node secondControls = node(false);
        Node first = node(false, node(true), firstControls);
        Node second = node(false, node(true), secondControls);
        Node root = node(false, navigation(first, second));
        assertEquals(set(firstControls, secondControls),
                RenderPathPolicy.branchesToHide(root, TREE));
    }

    @Test
    public void keepsNextLoadingPageVisibleUntilItsSurfaceCanBeCreated() {
        Node controls = node(false);
        Node playingPage = node(false, node(true), controls);
        Node nextTitle = node(false);
        Node nextSeekBar = node(false);
        Node loadingPage = node(false, nextTitle, nextSeekBar);
        Node pager = navigation(playingPage, loadingPage);
        Node unrelatedControlList = navigation(node(false), node(false));
        Node root = node(false, pager, unrelatedControlList);

        // Only navigation already on a real video path protects loading pages.
        // A separate list of buttons remains an ordinary hidden overlay branch.
        assertEquals(set(controls, unrelatedControlList),
                RenderPathPolicy.branchesToHide(root, TREE));

        loadingPage.children.add(node(true));
        assertEquals(set(controls, nextTitle, nextSeekBar, unrelatedControlList),
                RenderPathPolicy.branchesToHide(root, TREE));
    }

    @Test
    public void returnsOnlyTopHiddenBranchRatherThanEveryNestedControl() {
        Node overlay = node(false, node(false), node(false, node(false)));
        Node root = node(false, node(false, node(true)), overlay);
        assertEquals(set(overlay), RenderPathPolicy.branchesToHide(root, TREE));
    }

    @Test
    public void movingRenderIntoPreviouslyHiddenRecycledBranchProtectsNewPath() {
        Node render = node(true);
        Node firstControls = node(false);
        Node secondControls = node(false);
        Node first = node(false, render, firstControls);
        Node recycled = node(false, secondControls);
        Node root = node(false, first, recycled);
        assertEquals(set(firstControls, recycled),
                RenderPathPolicy.branchesToHide(root, TREE));

        // Selection must inspect all nodes even if the caller previously hid recycled.
        first.children.remove(render);
        recycled.children.add(render);
        assertEquals(set(first, secondControls),
                RenderPathPolicy.branchesToHide(root, TREE));

        recycled.children.remove(render);
        assertTrue(RenderPathPolicy.branchesToHide(root, TREE).isEmpty());
    }

    private static Node node(boolean render, Node... children) {
        return new Node(render, false, children);
    }

    private static Node navigation(Node... children) {
        return new Node(false, true, children);
    }

    private static Node gesture(Node... children) {
        Node node = node(false, children);
        node.gesture = true;
        return node;
    }

    private static Set<Node> set(Node... nodes) {
        return new HashSet<>(Arrays.asList(nodes));
    }

    private static final class Node {
        final boolean render;
        final boolean navigation;
        boolean gesture;
        final List<Node> children;

        Node(boolean render, boolean navigation, Node... children) {
            this.render = render;
            this.navigation = navigation;
            this.children = new ArrayList<>(Arrays.asList(children));
        }
    }
}
