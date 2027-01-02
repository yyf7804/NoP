package dev.nop.hongguolsp;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class BackgroundAudioModeTest {
    private static final class Engine {
        private int radio;
        private final boolean readable;
        private int writes;

        Engine(int radio) {
            this(radio, true);
        }

        Engine(int radio, boolean readable) {
            this.radio = radio;
            this.readable = readable;
        }

        private int getIntOption(int option) {
            assertEquals(480, option);
            return readable ? radio : -1;
        }
    }

    private static final class Player {
        private boolean U;
        private Engine h;
        private int surfaceWrites;

        Player(boolean withoutSurface, Engine engine) {
            U = withoutSurface;
            h = engine;
        }

        private void Z(boolean enabled) {
            surfaceWrites++;
            U = enabled;
        }

        private void setRadioMode(boolean enabled) {
            if (h != null) {
                h.writes++;
                h.radio = enabled ? 1 : 0;
            }
        }
    }

    @Test
    public void repeatedChecksDoNotRewriteUnchangedOptionsAndRestoreOriginalValues() {
        Engine engine = new Engine(0);
        Player player = new Player(false, engine);
        BackgroundAudioMode mode = new BackgroundAudioMode(PlaybackHost.LEGACY);
        assertTrue(mode.enable(player, false));
        assertTrue(player.U);
        assertEquals(1, engine.radio);
        assertFalse(mode.enable(player, false));
        assertFalse(mode.enable(player, true));
        assertEquals(1, player.surfaceWrites);
        assertEquals(1, engine.writes);
        mode.restore();
        assertFalse(player.U);
        assertEquals(0, engine.radio);
        assertEquals(2, player.surfaceWrites);
        assertEquals(2, engine.writes);
        mode.restore();
        assertEquals(2, player.surfaceWrites);
        assertEquals(2, engine.writes);
    }

    @Test
    public void existingAudioSettingsNeedNoWrites() {
        Engine engine = new Engine(1);
        Player player = new Player(true, engine);
        BackgroundAudioMode mode = new BackgroundAudioMode(PlaybackHost.LEGACY);
        assertFalse(mode.enable(player, false));
        mode.restore();
        assertTrue(player.U);
        assertEquals(1, engine.radio);
        assertEquals(0, player.surfaceWrites);
        assertEquals(0, engine.writes);
    }

    @Test
    public void engineReplacementKeepsPlayerBaselineAndCapturesReplacementBaseline() {
        Engine oldEngine = new Engine(1);
        Player player = new Player(false, oldEngine);
        BackgroundAudioMode mode = new BackgroundAudioMode(PlaybackHost.LEGACY);
        mode.enable(player, false);
        Engine replacement = new Engine(0);
        player.h = replacement;
        assertTrue(mode.enable(player, true));
        assertEquals(1, replacement.radio);
        assertEquals(1, player.surfaceWrites);
        mode.restore();
        assertFalse(player.U);
        assertEquals(1, oldEngine.radio);
        assertEquals(0, replacement.radio);
        assertEquals(2, replacement.writes);
    }

    @Test
    public void replacementAlreadyInAudioModeIsRestoredUsingItsOwnBaseline() {
        Engine oldEngine = new Engine(0);
        Player player = new Player(false, oldEngine);
        BackgroundAudioMode mode = new BackgroundAudioMode(PlaybackHost.LEGACY);
        mode.enable(player, false);
        Engine replacement = new Engine(1);
        player.h = replacement;
        assertFalse(mode.enable(player, false));
        mode.restore();
        assertFalse(player.U);
        assertEquals(1, replacement.radio);
        assertEquals(0, replacement.writes);
    }

    @Test
    public void engineCreatedLaterGetsItsOwnRadioSnapshot() {
        Player player = new Player(false, null);
        BackgroundAudioMode mode = new BackgroundAudioMode(PlaybackHost.LEGACY);
        assertTrue(mode.enable(player, true));
        assertTrue(player.U);
        player.h = new Engine(0);
        assertTrue(mode.enable(player, true));
        assertEquals(1, player.h.radio);
        mode.restore();
        assertFalse(player.U);
        assertEquals(0, player.h.radio);
    }

    @Test
    public void temporarilyMissingEngineDoesNotOverwriteItsOriginalSnapshot() {
        Engine engine = new Engine(0);
        Player player = new Player(false, engine);
        BackgroundAudioMode mode = new BackgroundAudioMode(PlaybackHost.LEGACY);
        mode.enable(player, false);
        player.h = null;
        assertFalse(mode.enable(player, true));
        player.h = engine;
        assertFalse(mode.enable(player, true));
        mode.restore();
        assertFalse(player.U);
        assertEquals(0, engine.radio);
    }

    @Test
    public void staleReadableOptionDoesNotRepeatSetterDuringPeriodicChecks() {
        Engine engine = new Engine(0);
        Player player = new Player(false, engine);
        BackgroundAudioMode mode = new BackgroundAudioMode(PlaybackHost.LEGACY);
        mode.enable(player, false);
        engine.radio = 0;
        player.U = false;
        assertTrue(mode.enable(player, true));
        assertEquals(0, engine.radio);
        assertEquals(1, engine.writes);
        assertTrue(player.U);
        assertFalse(mode.enable(player, true));
        assertEquals(1, engine.writes);
        mode.restore();
        assertEquals(0, engine.radio);
        assertFalse(player.U);
    }

    @Test
    public void unobservedReplacementIsNeverGivenTheOldEnginesBaseline() {
        Engine original = new Engine(0);
        Player player = new Player(false, original);
        BackgroundAudioMode mode = new BackgroundAudioMode(PlaybackHost.LEGACY);
        mode.enable(player, false);
        Engine replacement = new Engine(1);
        player.h = replacement;
        mode.restore();
        assertFalse(player.U);
        assertEquals(1, replacement.radio);
        assertEquals(0, replacement.writes);
    }

    @Test
    public void unreadableOptionIsAppliedOnceAndRestoredToHandlerDefault() {
        Engine engine = new Engine(0, false);
        Player player = new Player(false, engine);
        BackgroundAudioMode mode = new BackgroundAudioMode(PlaybackHost.LEGACY);
        assertTrue(mode.enable(player, false));
        assertFalse(mode.enable(player, true));
        assertEquals(1, engine.writes);
        mode.restore();
        assertEquals(0, engine.radio);
        assertEquals(2, engine.writes);
    }

    @Test
    public void explicitHostDisableReappliesUnreadableOptionWithoutChangingItsBaseline() {
        Engine engine = new Engine(0, false);
        Player player = new Player(false, engine);
        BackgroundAudioMode mode = new BackgroundAudioMode(PlaybackHost.LEGACY);
        mode.enable(player, false);
        player.setRadioMode(false);
        mode.markRadioDisabled(player);
        assertTrue(mode.enable(player, true));
        assertEquals(1, engine.radio);
        assertEquals(3, engine.writes);
        assertFalse(mode.enable(player, true));
        mode.restore();
        assertFalse(player.U);
        assertEquals(0, engine.radio);
        assertEquals(4, engine.writes);
    }

    @Test
    public void disablingAnotherPlayerDoesNotInvalidateTheCurrentEnginesAppliedState() {
        Engine engine = new Engine(0, false);
        Player player = new Player(false, engine);
        Player unrelated = new Player(false, new Engine(0, false));
        BackgroundAudioMode mode = new BackgroundAudioMode(PlaybackHost.LEGACY);
        mode.enable(player, false);
        mode.markRadioDisabled(unrelated);
        mode.markRadioDisabled(null);
        assertFalse(mode.enable(player, true));
        assertEquals(1, engine.writes);
        mode.restore();
        assertEquals(0, engine.radio);
        assertEquals(2, engine.writes);
    }

    @Test
    public void switchingPlayerRestoresPreviousBeforeChangingTheNextPlayer() {
        Player first = new Player(false, new Engine(0));
        Player second = new Player(false, new Engine(0));
        BackgroundAudioMode mode = new BackgroundAudioMode(PlaybackHost.LEGACY);
        mode.enable(first, false);
        mode.enable(second, false);
        assertFalse(first.U);
        assertEquals(0, first.h.radio);
        assertTrue(second.U);
        assertEquals(1, second.h.radio);
        mode.restore();
        assertFalse(second.U);
        assertEquals(0, second.h.radio);
    }
}
