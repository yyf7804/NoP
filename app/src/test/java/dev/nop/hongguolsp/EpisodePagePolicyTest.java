package dev.nop.hongguolsp;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class EpisodePagePolicyTest {
    private static final String PORTRAIT =
            "com.dragon.read.component.shortvideo.impl.ShortSeriesActivity";
    private static final String LANDSCAPE =
            "com.dragon.read.component.shortvideo.impl.fullscreen.ShortSeriesLandActivity";
    private static final String HOME = "com.dragon.read.pages.main.MainFragmentActivity";
    private static final String DETAIL =
            "com.dragon.read.component.shortvideo.impl.seriesdetail.ShortSeriesDetailActivity";

    @Test
    public void enteredPortraitEpisodeIsEligible() {
        assertTrue(EpisodePagePolicy.isEpisodeActivity(PORTRAIT));
    }

    @Test
    public void enteredLandscapeEpisodeIsEligible() {
        assertTrue(EpisodePagePolicy.isEpisodeActivity(LANDSCAPE));
    }

    @Test
    public void homeAndFeedRemainIneligibleDespiteSharedPlayerImplementation() {
        assertFalse(EpisodePagePolicy.isEpisodeActivity(HOME));
        assertFalse(EpisodePagePolicy.isEpisodeActivity("com.dragon.read.pages.home.HomeActivity"));
        assertFalse(EpisodePagePolicy.isEpisodeActivity("com.dragon.read.pages.feed.FeedActivity"));
    }

    @Test
    public void detailsIntroAndMineAreNotPlaybackScreens() {
        assertFalse(EpisodePagePolicy.isEpisodeActivity(DETAIL));
        assertFalse(EpisodePagePolicy.isEpisodeActivity(
                "com.dragon.read.component.shortvideo.impl.ShortSeriesIntroActivity"));
        assertFalse(EpisodePagePolicy.isEpisodeActivity("com.dragon.read.pages.mine.MineActivity"));
    }

    @Test
    public void unknownOrMissingOwnerCannotEnableBackgroundPlayback() {
        assertFalse(EpisodePagePolicy.isEpisodeActivity(null));
        assertFalse(EpisodePagePolicy.isEpisodeActivity(""));
        assertFalse(EpisodePagePolicy.isEpisodeActivity("unknown.Activity"));
        assertFalse(EpisodePagePolicy.isEpisodeActivity(PORTRAIT + "Preview"));
        assertFalse(EpisodePagePolicy.isEpisodeActivity("preview." + LANDSCAPE));
    }

    @Test
    public void enabledSettingAllowsBothEnteredEpisodeOrientations() {
        assertTrue(allows(true, PORTRAIT));
        assertTrue(allows(true, LANDSCAPE));
    }

    @Test
    public void disabledSettingStopsBackgroundRetentionInBothEpisodeOrientations() {
        assertFalse(allows(false, PORTRAIT));
        assertFalse(allows(false, LANDSCAPE));
    }

    @Test
    public void enablingSettingNeverGrantsPlaybackToNonEpisodePages() {
        for (String owner : new String[] {HOME, DETAIL,
                "com.dragon.read.pages.home.HomeActivity",
                "com.dragon.read.pages.feed.FeedActivity",
                "com.dragon.read.component.shortvideo.impl.ShortSeriesIntroActivity",
                "com.dragon.read.pages.mine.MineActivity", "unknown.Activity", "", null}) {
            assertFalse("Background playback must remain disabled for " + owner, allows(true, owner));
            assertFalse("Disabled setting must stay disabled for " + owner, allows(false, owner));
        }
    }

    private static boolean allows(boolean enabled, String owner) {
        return EpisodePagePolicy.allowsBackgroundPlayback(enabled,
                EpisodePagePolicy.isEpisodeActivity(owner));
    }
}
