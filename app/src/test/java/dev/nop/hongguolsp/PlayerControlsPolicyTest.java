package dev.nop.hongguolsp;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class PlayerControlsPolicyTest {
    private final PlayerControlsPolicy policy = new PlayerControlsPolicy();

    @Test
    public void waitsOneSecondAfterPlayAndDoesNotPostponeOnLayout() {
        assertEquals(1100, policy.update("first", 100));
        assertEquals(1100, policy.update("first", 1099));
        assertFalse(policy.canPause("first", 1099));
        assertTrue(policy.canPause("first", 1100));
        assertEquals(1100, policy.update("first", 3000));
    }

    @Test
    public void pauseDuringCountdownCancelsIt() {
        policy.update("first", 100);
        assertEquals(0, policy.update(null, 850));
        assertFalse(policy.canPause("first", 1100));
        assertEquals(0, policy.update(null, 1600));
    }

    @Test
    public void pauseRestoresAndResumeStartsAnotherFullSecond() {
        policy.update("first", 0);
        assertTrue(policy.canPause("first", 1200));
        assertEquals(0, policy.update(null, 1201));
        assertFalse(policy.canPause("first", 4000));
        assertEquals(5000, policy.update("first", 4000));
        assertFalse(policy.canPause("first", 4999));
        assertTrue(policy.canPause("first", 5000));
    }

    @Test
    public void newEpisodeRejectsOldTapAndGetsItsOwnCountdown() {
        policy.update("first", 100);
        assertFalse(policy.canPause("second", 1400));
        assertEquals(2400, policy.update("second", 1400));
        assertFalse(policy.canPause("first", 2500));
        assertTrue(policy.canPause("second", 2500));
    }

    @Test
    public void changingPageDuringCountdownInvalidatesOriginalDeadline() {
        policy.update("first", 100);
        assertEquals(2050, policy.update("second", 1050));
        assertFalse(policy.canPause("second", 1100));
    }

    @Test
    public void leavingPageOrTurningSwitchOffDisarmsEvenAnExpiredTimer() {
        policy.update("first", 0);
        policy.reset();
        assertFalse(policy.canPause("first", 2000));
        assertEquals(3000, policy.update("first", 2000));
    }

    @Test
    public void unidentifiedVideoOrStoppedPlayerKeepsControlsVisible() {
        assertEquals(0, policy.update("", 1000));
        assertEquals(0, policy.update(null, 3000));
        assertFalse(policy.canPause(null, 5000));
        assertFalse(policy.canPause("", 5000));
    }
}
