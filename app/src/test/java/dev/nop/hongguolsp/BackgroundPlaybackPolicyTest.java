package dev.nop.hongguolsp;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class BackgroundPlaybackPolicyTest {
    private static final String PORTRAIT_ADAPTER =
            "com.dragon.read.component.shortvideo.impl.v2.view.adapter.f";
    private static final String BASE_ADAPTER =
            "com.dragon.read.component.shortvideo.impl.v2.view.adapter.a";
    private static final String PORTRAIT_FRAGMENT =
            "com.dragon.read.component.shortvideo.impl.v2.ShortSeriesSingleFragment";
    private static final String LANDSCAPE_FRAGMENT =
            "com.dragon.read.component.shortvideo.impl.fullscreen.ShortSeriesLandFragment";

    @Test
    public void portraitEpisodeStopRetainsPlaybackWhenAppGoesToBackground() {
        assertTrue(background(
                frame(PORTRAIT_ADAPTER, "n"),
                frame(PORTRAIT_FRAGMENT, "onStop"),
                frame("android.app.Activity", "performStop")));
    }

    @Test
    public void landscapeEpisodePauseRetainsPlaybackWhenAppGoesToBackground() {
        assertTrue(background(
                frame(BASE_ADAPTER, "n"),
                frame(LANDSCAPE_FRAGMENT, "onPause"),
                frame("android.app.Activity", "performPause")));
    }

    @Test
    public void sdkLifecycleRetainsPlaybackWithoutAnAppPackageFrame() {
        assertTrue(background(
                frame("com.ss.android.videoshop.context.VideoContext", "pause"),
                frame("com.ss.android.videoshop.context.VideoContext", "onLifeCycleOnPause")));
    }

    @Test
    public void frameworkDispatchCoversObfuscatedEpisodePlayerBeforeSuperPause() {
        assertTrue(background(
                frame("yy4.i", "n"),
                frame("zz4.a", "b"),
                frame("android.app.Activity", "performPause")));
    }

    @Test
    public void foregroundNavigationAllowsOldEpisodeToStop() {
        assertFalse(BackgroundPlaybackPolicy.shouldKeepPlaying(true, true, false,
                new StackTraceElement[] {
                        frame(PORTRAIT_ADAPTER, "n"),
                        frame(PORTRAIT_FRAGMENT, "onStop")
                }));
    }

    @Test
    public void automaticHandoffAllowsPreviousPlayerToPauseAndRelease() {
        assertFalse(background(
                frame("sc5.y", "pause"),
                frame("com.dragon.read.component.shortvideo.impl.v2.view.adapter.PlayerHandlerExt", "c"),
                frame(BASE_ADAPTER, "O0"),
                frame(PORTRAIT_ADAPTER, "e2"),
                frame("sc5.y", "onCompletion")));
        assertFalse(background(
                frame("com.ss.ttvideoengine.TTVideoEngine", "stop"),
                frame("sc5.y", "release"),
                frame(BASE_ADAPTER, "k3"),
                frame("android.os.Handler", "dispatchMessage")));
    }

    @Test
    public void manualPauseIsAllowedEvenWithStaleBackgroundEvidence() {
        assertFalse(background(
                frame(PORTRAIT_ADAPTER, "n"),
                frame("com.dragon.read.component.shortvideo.impl.v2.view.PlayerControls", "onClick")));
    }

    @Test
    public void backgroundNotificationPauseIsAllowed() {
        assertFalse(background(
                frame("com.ss.ttvideoengine.TTVideoEngine", "pause"),
                frame("com.dragon.read.player.MediaSessionCallback", "onPause")));
    }

    @Test
    public void headsetMediaButtonStopTakesPriorityOverLifecycleEvidence() {
        assertFalse(background(
                frame(PORTRAIT_FRAGMENT, "onStop"),
                frame("com.dragon.read.player.MediaButtonReceiver", "onReceive")));
    }

    @Test
    public void audioFocusLossTakesPriorityOverLifecycleEvidence() {
        assertFalse(background(
                frame("com.ss.ttvideoengine.TTVideoEngine", "pause"),
                frame(PORTRAIT_FRAGMENT, "onStop"),
                frame("com.dragon.read.player.AudioFocusListener", "onAudioFocusChange")));
    }

    @Test
    public void destroyAndReleaseCleanupStillRunsAfterLifecyclePause() {
        assertFalse(background(
                frame("com.ss.ttvideoengine.TTVideoEngine", "release"),
                frame(PORTRAIT_FRAGMENT, "onStop"),
                frame(PORTRAIT_FRAGMENT, "onDestroyView")));
        assertFalse(background(
                frame("com.ss.ttvideoengine.MediaPlayerWrapper", "release"),
                frame("android.app.Activity", "performStop"),
                frame("android.app.Activity", "performDestroy")));
    }

    @Test
    public void finishingOrChangingConfigurationAllowsEpisodeCleanup() {
        assertFalse(BackgroundPlaybackPolicy.shouldKeepPlaying(false, true, true,
                new StackTraceElement[] {
                        frame(PORTRAIT_ADAPTER, "n"),
                        frame(PORTRAIT_FRAGMENT, "onStop")
                }));
    }

    @Test
    public void lifecycleAloneDoesNotProveAppIsInBackground() {
        assertFalse(BackgroundPlaybackPolicy.shouldKeepPlaying(false, false, false,
                new StackTraceElement[] {
                        frame(PORTRAIT_ADAPTER, "n"),
                        frame(PORTRAIT_FRAGMENT, "onStop")
                }));
    }

    @Test
    public void asynchronousShortPlayCallbackDoesNotImplyLifecyclePause() {
        assertFalse(background(
                frame(PORTRAIT_ADAPTER, "n"),
                frame("com.dragon.read.component.shortvideo.impl.v2.PlayerListener", "onShortPlay"),
                frame("android.os.Handler", "dispatchMessage")));
    }

    @Test
    public void adFramesAfterLifecycleFramesPreventAdPlaybackRetention() {
        assertFalse(background(
                frame("android.app.Activity", "performPause"),
                frame(PORTRAIT_FRAGMENT, "onStop"),
                frame("com.bytedance.android.ad.sdk.impl.video.AdVideoViewNG", "pause")));
        assertFalse(background(
                frame(PORTRAIT_FRAGMENT, "onStop"),
                frame("com.dragon.read.ad.banner.ui.BaseBannerView", "onEnterBackground")));
    }

    @Test
    public void lynxCardCanStopEvenWhenTheEpisodeIsRetained() {
        assertFalse(background(
                frame("com.ss.ttvideoengine.TTVideoEngine", "pause"),
                frame("t21.g", "pause"),
                frame("com.bytedance.lynx.media.AbsMediaEngineView", "pause"),
                frame(PORTRAIT_FRAGMENT, "onStop")));
        assertFalse(background(
                frame("android.app.Activity", "performStop"),
                frame("com.bytedance.lynx.media.LynxVideoEngineUI$$MethodInvoker", "invoke")));
        assertTrue(background(
                frame("com.ss.ttvideoengine.TTVideoEngine", "pause"),
                frame("sc5.y", "pause"),
                frame(PORTRAIT_FRAGMENT, "onStop")));
    }

    @Test
    public void userActionLaterInStackStillOverridesLifecycleEvidence() {
        assertFalse(background(
                frame(PORTRAIT_FRAGMENT, "onStop"),
                frame("com.dragon.read.component.shortvideo.impl.v2.view.PlayerControls", "onClick")));
    }

    private static boolean background(StackTraceElement... stack) {
        return BackgroundPlaybackPolicy.shouldKeepPlaying(false, true, false, stack);
    }

    private static StackTraceElement frame(String className, String methodName) {
        return new StackTraceElement(className, methodName, null, -1);
    }
}
