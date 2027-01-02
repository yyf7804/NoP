package dev.nop.hongguolsp;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class PlaybackHostTest {
    private static final PlaybackHost.Profile CURRENT = PlaybackHost.CURRENT;
    private static final PlaybackHost.Profile LEGACY = PlaybackHost.LEGACY;

    private static class CurrentAdapter {
        int F;
        Object D, k, p;
        boolean T2;
        boolean x2 = true;
        final String[] ids = {"first", "second", "third", ""};
        final Player[] players = {new Player(), new Player(), new Player()};
        int getItemCount() { return ids.length; }
        String Y3(int position) { return ids[position]; }
        Player v3() { return players[F]; }
        float x3() { return 1.0f; }
        Object J3() { return D; }
        Object T0() { return null; }
        void Y2(int index, boolean smooth) { }
        boolean E4(int index) {
            if (!T2) return false;
            F = index;
            return true;
        }
        void U1(boolean enabled) { T2 = enabled; }
        boolean B2(int index, int priority, Object item) { return true; }
        boolean X0(int index, int priority, String key, Object item) { return true; }
    }

    private static final class Player {
        boolean V;
        int U = 7;
        Player h = this;
        int radio;
        int writes;
        void v(boolean value) { V = value; }
        int getIntOption(int option) { return radio; }
        void setRadioMode(boolean value) { writes++; radio = value ? 1 : 0; }
    }

    private static final class OldAdapter {
        int D;
        Object B, k, p;
        boolean x2;
        final Object player = new Object();
        int getItemCount() { return 2; }
        String S3(int position) { return "video-" + position; }
        Object p3() { return player; }
        Object E3() { return B; }
        Object L0() { return null; }
        void W2(int index, boolean smooth) { }
        boolean w4(int index) { D = index; return true; }
        void T1(boolean enabled) { x2 = enabled; }
    }

    private static class Callback {
        CurrentAdapter b;
        int e;
        Object invoke() { return null; }
    }

    @Test public void distinguishesReusedClassNamesAndCallbackOwners() {
        assertTrue(CURRENT.supportsAdapter(CurrentAdapter.class));
        assertTrue(LEGACY.supportsAdapter(OldAdapter.class));
        assertFalse(CURRENT.supportsAdapter(OldAdapter.class));
        assertFalse(LEGACY.supportsAdapter(CurrentAdapter.class));
        assertFalse(LEGACY.supportsAdapter(Callback.class));
        assertTrue(CURRENT.supportsDeferred(Callback.class, CurrentAdapter.class));
        assertFalse(LEGACY.supportsDeferred(Callback.class, OldAdapter.class));
        assertThrows(IllegalArgumentException.class, () -> PlaybackHost.adapter(new Callback()));
    }

    @Test public void backgroundHandoffUsesOnlySelectedPlayerAndRestoresBothEngines() {
        CurrentAdapter adapter = new CurrentAdapter();
        BackgroundAudioMode mode = new BackgroundAudioMode(CURRENT);
        boolean original = HostReflection.getBooleanField(adapter, CURRENT.background);
        assertFalse(original);
        for (int target = 1; target <= 2; target++) {
            AutoNextPolicy request = CURRENT.transition(adapter, target);
            assertNotNull(request);
            assertFalse(CURRENT.matchesTarget(adapter, adapter.players[target], request));
            HostReflection.callMethod(adapter, CURRENT.setBackground, true);
            HostReflection.callMethod(adapter, CURRENT.selected, target);
            assertTrue(CURRENT.matchesTarget(adapter, adapter.players[target], request));
            assertFalse(CURRENT.matchesTarget(adapter, adapter.players[3 - target], request));
            assertTrue(mode.enable(adapter.v3(), false));
            assertFalse(mode.enable(adapter.v3(), false));
            assertTrue(adapter.v3().V);
            assertEquals(1, adapter.v3().radio);
            assertEquals(1, adapter.v3().writes);
            assertFalse(adapter.players[target - 1].V);
            assertEquals(0, adapter.players[target - 1].radio);
        }
        mode.restore();
        HostReflection.callMethod(adapter, CURRENT.setBackground, original);
        assertFalse(adapter.T2);
        assertTrue(adapter.x2);
        for (Player player : adapter.players) {
            assertFalse(player.V);
            assertEquals(0, player.radio);
            assertEquals(7, player.U);
        }
    }

    @Test public void ignoresNonVideoAndStaleTargetsBeforeTouchingAnotherPlayer() {
        CurrentAdapter adapter = new CurrentAdapter();
        assertNull(CURRENT.transition(adapter, -1));
        assertNull(CURRENT.transition(adapter, 3));
        assertNull(CURRENT.transition(adapter, 4));
        AutoNextPolicy request = CURRENT.transition(adapter, 1);
        adapter.F = 1;
        adapter.ids[1] = "replacement";
        assertFalse(CURRENT.matchesTarget(adapter, adapter.v3(), request));
    }

    @Test public void legacyTransitionStillRecognizesTheSelectedPlayer() {
        OldAdapter adapter = new OldAdapter();
        AutoNextPolicy request = LEGACY.transition(adapter, 1);
        assertNotNull(request);
        HostReflection.callMethod(adapter, LEGACY.selected, 1);
        assertTrue(LEGACY.matchesTarget(adapter, adapter.player, request));
        assertFalse(LEGACY.matchesTarget(adapter, new Object(), request));
    }

    @Test public void currentRowInsertionsKeepVideoContent() throws Exception {
        assertEquals(3, EpisodeAdPolicy.insertionMethod(CurrentAdapter.class, "B2").getParameterCount());
        assertEquals(4, EpisodeAdPolicy.insertionMethod(CurrentAdapter.class, "X0").getParameterCount());
        for (String name : new String[] {"v2.view.adapter.d", "v2.view.adapter.e", "fullscreen.k0"}) {
            String adapter = "com.dragon.read.component.shortvideo.impl." + name;
            assertTrue(EpisodeAdPolicy.shouldReject(adapter, "com.bytedance.tomato.onestop.base.model.OneStopAdModel"));
            assertFalse(EpisodeAdPolicy.shouldReject(adapter, "com.dragon.read.component.shortvideo.data.saas.video.SaasVideoDataWrapper"));
        }
    }
}
