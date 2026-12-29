package dev.nop.hongguolsp;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class EpisodeAdPolicyTest {
    private static final String PORTRAIT =
            "com.dragon.read.component.shortvideo.impl.v2.view.adapter.f";
    private static final String FEED =
            "com.dragon.read.component.shortvideo.impl.v2.view.adapter.e";
    private static final String LANDSCAPE =
            "com.dragon.read.component.shortvideo.impl.fullscreen.d";
    private static final String NATURAL_CARD =
            "com.bytedance.tomato.onestop.base.model.OneStopAdModel$AdRemainNaturalMaterials";
    private static final String ONE_STOP =
            "com.bytedance.tomato.onestop.base.model.OneStopAdModel";
    private static final String LANDSCAPE_CARD =
            "com.dragon.read.ad.onestop.serieslandscape.model.LandscapeOneStopAdModel";
    private static final String EPISODE =
            "com.dragon.read.component.shortvideo.data.saas.video.SaasVideoDataWrapper";

    @Test
    public void rejectsNaturalCardsInBothEpisodeAdapters() {
        assertTrue(EpisodeAdPolicy.shouldReject(PORTRAIT, NATURAL_CARD));
        assertTrue(EpisodeAdPolicy.shouldReject(FEED, NATURAL_CARD));
        assertTrue(EpisodeAdPolicy.shouldReject(LANDSCAPE, NATURAL_CARD));
    }

    @Test
    public void landscapeWrapperCanFollowAnAlreadyRejectedNaturalCardInPortraitPager() {
        assertTrue(EpisodeAdPolicy.shouldReject(PORTRAIT, NATURAL_CARD));
        assertTrue(EpisodeAdPolicy.shouldReject(PORTRAIT, LANDSCAPE_CARD));
        assertFalse(EpisodeAdPolicy.shouldReject(PORTRAIT, EPISODE));
        assertTrue(EpisodeAdPolicy.shouldReject(LANDSCAPE, LANDSCAPE_CARD));
    }

    @Test
    public void rejectsUnwrappedOneStopRowsInBothEpisodeAdapters() {
        assertTrue(EpisodeAdPolicy.shouldReject(PORTRAIT, ONE_STOP));
        assertTrue(EpisodeAdPolicy.shouldReject(LANDSCAPE, ONE_STOP));
    }

    @Test
    public void keepsEpisodeContentAndDoesNotMatchHoldersOrViews() {
        for (String adapter : new String[] {PORTRAIT, FEED, LANDSCAPE}) {
            assertFalse(EpisodeAdPolicy.shouldReject(adapter, EPISODE));
            assertFalse(EpisodeAdPolicy.shouldReject(adapter, null));
            assertFalse(EpisodeAdPolicy.shouldReject(adapter, "q94.r"));
            assertFalse(EpisodeAdPolicy.shouldReject(adapter, "e83.i$a"));
            assertFalse(EpisodeAdPolicy.shouldReject(adapter, "com.bytedance.lynx.media.LynxVideoEngineUI"));
        }
    }

    @Test
    public void keepsOtherOneStopModelsAndSimilarNames() {
        assertFalse(EpisodeAdPolicy.shouldReject(PORTRAIT, ONE_STOP + "$Other"));
        assertFalse(EpisodeAdPolicy.shouldReject(PORTRAIT, NATURAL_CARD + "Info"));
        assertFalse(EpisodeAdPolicy.shouldReject(LANDSCAPE, LANDSCAPE_CARD + "Info"));
        assertFalse(EpisodeAdPolicy.shouldReject(PORTRAIT, "other.LandscapeOneStopAdModel"));
        assertFalse(EpisodeAdPolicy.shouldReject(LANDSCAPE, "other.OneStopAdModel"));
        assertFalse(EpisodeAdPolicy.shouldReject(PORTRAIT, "other.AdRemainNaturalMaterials"));
    }

    @Test
    public void leavesOtherAdaptersAlone() {
        for (String card : new String[] {NATURAL_CARD, ONE_STOP, LANDSCAPE_CARD}) {
            assertFalse(EpisodeAdPolicy.shouldReject(null, card));
            assertFalse(EpisodeAdPolicy.shouldReject("kz4.f", card));
            assertFalse(EpisodeAdPolicy.shouldReject(PORTRAIT + "1", card));
            assertFalse(EpisodeAdPolicy.shouldReject(
                    "com.dragon.read.component.shortvideo.impl.feedtab.a", card));
        }
    }

    @Test
    public void resolvesBothInsertionsWithoutPickingAnotherOverload() throws Exception {
        assertEquals(Adapter.class.getDeclaredMethod("H2", int.class, int.class, Object.class),
                EpisodeAdPolicy.insertionMethod(Adapter.class, "H2"));
        assertEquals(Adapter.class.getDeclaredMethod("P0", int.class, int.class, String.class, Object.class),
                EpisodeAdPolicy.insertionMethod(Adapter.class, "P0"));
        assertEquals(Adapter.class.getDeclaredMethod("H2", int.class, int.class, Object.class),
                EpisodeAdPolicy.insertionMethod(SubAdapter.class, "H2"));
    }

    @Test
    public void avoidsLaterInsertionAndUnknownSignatures() {
        assertThrows(NoSuchMethodException.class, () -> EpisodeAdPolicy.insertionMethod(Adapter.class, "P4"));
        assertThrows(NoSuchMethodException.class, () -> EpisodeAdPolicy.insertionMethod(Object.class, "H2"));
        assertThrows(NoSuchMethodException.class, () -> EpisodeAdPolicy.insertionMethod(Changed.class, "P0"));
    }

    @Test
    public void ignoresIncompatibleReturnTypesStaticAndAbstractMethods() {
        assertThrows(NoSuchMethodException.class, () -> EpisodeAdPolicy.insertionMethod(Changed.class, "H2"));
        assertThrows(NoSuchMethodException.class, () -> EpisodeAdPolicy.insertionMethod(Other.class, "H2"));
        assertThrows(NoSuchMethodException.class, () -> EpisodeAdPolicy.insertionMethod(Other.class, "P0"));
    }

    private static class Adapter {
        boolean H2(int index, int priority, Object item) { return true; }
        boolean H2(int index, Object item) { return true; }
        boolean P0(int index, int priority, String key, Object item) { return true; }
        boolean P4(int index, Object item) { return true; }
    }

    private static final class SubAdapter extends Adapter {
    }

    private static final class Changed {
        int H2(int index, int priority, Object item) { return 0; }
        boolean P0(int index, int priority, Object item, String key) { return true; }
    }

    private abstract static class Other {
        static boolean H2(int index, int priority, Object item) { return true; }
        abstract boolean P0(int index, int priority, String key, Object item);
    }
}
