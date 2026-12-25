package dev.nop.hongguolsp;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ScreenOffPolicyTest {
    @Test
    public void playingSelectionIsEligibleIncludingFirstEpisode() {
        assertTrue(ScreenOffPolicy.matches(0, 0, "a", "a", true, false));
        assertTrue(ScreenOffPolicy.matches(17, 17, "b", "b", true, false));
    }

    @Test
    public void ignoresPausesAndSharedPoolPlayers() {
        assertFalse(ScreenOffPolicy.matches(0, 0, "a", "a", false, false));
        assertFalse(ScreenOffPolicy.matches(0, 0, "a", "a", true, true));
    }

    @Test
    public void ignoresPageChangesAndPreloadedNeighbours() {
        assertFalse(ScreenOffPolicy.matches(-1, -1, "a", "a", true, false));
        assertFalse(ScreenOffPolicy.matches(1, 2, "a", "a", true, false));
        assertFalse(ScreenOffPolicy.matches(1, 1, "a", "b", true, false));
    }

    @Test
    public void missingVideoIdsCannotMatchAdOrLoadingPages() {
        assertFalse(ScreenOffPolicy.matches(1, 1, null, null, true, false));
        assertFalse(ScreenOffPolicy.matches(1, 1, "", "", true, false));
        assertFalse(ScreenOffPolicy.matches(1, 1, "a", null, true, false));
    }

    @Test
    public void restoresTheActualEngineModeWhenItDiffersFromFactoryDefaults() {
        assertTrue(ScreenOffPolicy.originalRadio(1, false));
        assertFalse(ScreenOffPolicy.originalRadio(0, true));
    }

    @Test
    public void unavailableEngineOptionsFallBackToTheHandler() {
        assertTrue(ScreenOffPolicy.originalRadio(null, true));
        assertFalse(ScreenOffPolicy.originalRadio(-1, false));
        assertTrue(ScreenOffPolicy.originalRadio(-1, true));
        assertFalse(ScreenOffPolicy.originalRadio(2, false));
    }
}
