package dev.nop.hongguolsp;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class AdViewPolicyTest {
    @Test
    public void matchesRedGuoSplashSdkViews() {
        assertTrue(AdViewPolicy.isAdClassName(
                "com.ss.android.ad.splash.core.video.BDASplashVideoView"));
        assertTrue(AdViewPolicy.isAdClassName(
                "com.ss.android.ad.splash.core.ui.interact.SplashAdInteractView"));
        assertTrue(AdViewPolicy.isAdClassName("com.ss.android.ad.splash.unit.view.c"));
    }

    @Test
    public void keepsUnrelatedSsViewsAndNullSafe() {
        assertFalse(AdViewPolicy.isAdClassName("com.ss.android.videoshop.context.a"));
        assertFalse(AdViewPolicy.isAdClassName("com.dragon.read.pages.main.MainActivity"));
        assertFalse(AdViewPolicy.isAdClassName(null));
    }

    @Test
    public void keepsExistingAdSdkCoverage() {
        assertTrue(AdViewPolicy.isAdClassName("com.dragon.read.ad.banner.AdView"));
        assertTrue(AdViewPolicy.isAdClassName("com.bytedance.android.ad.sdk.impl.video.AdView"));
        assertTrue(AdViewPolicy.isAdClassName("com.bytedance.reader_ad.banner_ad.BannerView"));
    }
}
