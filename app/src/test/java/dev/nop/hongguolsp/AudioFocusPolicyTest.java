package dev.nop.hongguolsp;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class AudioFocusPolicyTest {
    @Test
    public void selectedEpisodeCanPrepareFocusBeforePlaybackStarts() {
        assertTrue(AudioFocusPolicy.matchesEpisode(true, true, 0, 0, "episode", "episode", false));
        assertTrue(AudioFocusPolicy.matchesEpisode(true, true, 3, 3, "episode", "episode", false));
    }

    @Test
    public void episodeMatchRequiresEnabledCurrentSelectedPlayerOutsidePool() {
        assertFalse(AudioFocusPolicy.matchesEpisode(false, true, 0, 0, "episode", "episode", false));
        assertFalse(AudioFocusPolicy.matchesEpisode(true, false, 0, 0, "episode", "episode", false));
        assertFalse(AudioFocusPolicy.matchesEpisode(true, true, -1, -1, "episode", "episode", false));
        assertFalse(AudioFocusPolicy.matchesEpisode(true, true, 0, -1, "episode", "episode", false));
        assertFalse(AudioFocusPolicy.matchesEpisode(true, true, 0, 1, "episode", "episode", false));
        assertFalse(AudioFocusPolicy.matchesEpisode(true, true, 0, 0, "episode", "episode", true));
    }

    @Test
    public void episodeMatchRequiresNonemptyEqualIds() {
        assertFalse(AudioFocusPolicy.matchesEpisode(true, true, 0, 0, null, "episode", false));
        assertFalse(AudioFocusPolicy.matchesEpisode(true, true, 0, 0, "episode", null, false));
        assertFalse(AudioFocusPolicy.matchesEpisode(true, true, 0, 0, null, null, false));
        assertFalse(AudioFocusPolicy.matchesEpisode(true, true, 0, 0, "", "", false));
        assertFalse(AudioFocusPolicy.matchesEpisode(true, true, 0, 0, "", "episode", false));
        assertFalse(AudioFocusPolicy.matchesEpisode(true, true, 0, 0, "episode", "", false));
        assertFalse(AudioFocusPolicy.matchesEpisode(true, true, 0, 0, "episode", "other", false));
    }

    @Test
    public void duckingProtectionRequiresScopedKnownEpisodeRequest() {
        assertTrue(AudioFocusPolicy.shouldPreventDucking(true, "hz4.d", 1, 1, 2));
        assertTrue(AudioFocusPolicy.shouldPreventDucking(true, "l15.b", 1, 1, 2));
        assertFalse(AudioFocusPolicy.shouldPreventDucking(false, "l15.b", 1, 1, 2));
        assertFalse(AudioFocusPolicy.shouldPreventDucking(true, "l15.b", 2, 1, 2));
        assertFalse(AudioFocusPolicy.shouldPreventDucking(false, "hz4.d", 1, 1, 2));
        assertFalse(AudioFocusPolicy.shouldPreventDucking(true, null, 1, 1, 2));
        assertFalse(AudioFocusPolicy.shouldPreventDucking(true, "", 1, 1, 2));
        assertFalse(AudioFocusPolicy.shouldPreventDucking(true, "hz4.d$a", 1, 1, 2));
        assertFalse(AudioFocusPolicy.shouldPreventDucking(true, "other", 1, 1, 2));
        assertFalse(AudioFocusPolicy.shouldPreventDucking(true, "hz4.d", 0, 1, 2));
        assertFalse(AudioFocusPolicy.shouldPreventDucking(true, "hz4.d", 2, 1, 2));
        assertFalse(AudioFocusPolicy.shouldPreventDucking(true, "hz4.d", 1, 0, 2));
        assertFalse(AudioFocusPolicy.shouldPreventDucking(true, "hz4.d", 1, 2, 2));
        assertFalse(AudioFocusPolicy.shouldPreventDucking(true, "hz4.d", 1, 1, 0));
        assertFalse(AudioFocusPolicy.shouldPreventDucking(true, "hz4.d", 1, 1, 1));
    }
}
