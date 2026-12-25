package dev.nop.hongguolsp;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class AutoNextPolicyTest {
    private final AutoNextPolicy next = AutoNextPolicy.forRequest(1, 2, 4, "a", "b");

    @Test
    public void acceptsThePositionChosenByTheHostInEitherOrientation() {
        assertNotNull(next);
        assertNotNull(AutoNextPolicy.forRequest(1, 3, 5, "a", "d"));
        assertNotNull(AutoNextPolicy.forRequest(2, 0, 4, "a", "c"));
    }

    @Test
    public void lastEpisodeAndOutOfBoundsSelectionsAreNotAdvanced() {
        assertNull(AutoNextPolicy.forRequest(3, 4, 4, "d", "e"));
        assertNull(AutoNextPolicy.forRequest(2, -1, 4, "c", "d"));
        assertNull(AutoNextPolicy.forRequest(-1, 0, 4, "c", "d"));
        assertNull(AutoNextPolicy.forRequest(4, 0, 4, "c", "d"));
    }

    @Test
    public void ignoresLoopReplayAndDuplicateRequests() {
        assertNull(AutoNextPolicy.forRequest(2, 2, 3, "a", "b"));
        assertNull(AutoNextPolicy.forRequest(1, 2, 3, "a", "a"));
    }

    @Test
    public void loadingAndNonVideoRowsDoNotQualify() {
        assertNull(AutoNextPolicy.forRequest(0, 1, 3, "a", null));
        assertNull(AutoNextPolicy.forRequest(0, 1, 3, "a", ""));
        assertNull(AutoNextPolicy.forRequest(0, 1, 3, null, "a"));
        assertNull(AutoNextPolicy.forRequest(0, 1, 3, "", "a"));
    }

    @Test
    public void pagerMustFirstConfirmTheNewPosition() {
        assertFalse(next.matches(1, 1, "b"));
        assertFalse(next.matches(1, 2, "b"));
        assertTrue(next.matches(2, 1, "b"));
        assertTrue(next.matches(2, 2, "b"));
    }

    @Test
    public void staleCallbackAfterRefreshOrAnotherSelectionDoesNothing() {
        assertFalse(next.matches(2, 1, "replacement"));
        assertFalse(next.matches(2, 2, null));
        assertFalse(next.matches(3, 3, "b"));
        assertFalse(next.matches(2, 3, "b"));
    }

    @Test
    public void consecutiveTransitionsUseSeparateVideoIdentities() {
        AutoNextPolicy third = AutoNextPolicy.forRequest(2, 3, 4, "b", "c");
        assertTrue(next.matches(2, 1, "b"));
        assertFalse(next.matches(3, 2, "c"));
        assertTrue(third.matches(3, 2, "c"));
        assertTrue(third.matches(3, 3, "c"));
    }
}
