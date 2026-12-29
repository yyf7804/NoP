package dev.nop.hongguolsp;

/** Class-name based ad view coverage shared by the host hook and unit tests. */
final class AdViewPolicy {
    private AdViewPolicy() {
    }

    static boolean isAdClassName(String className) {
        return className != null && (className.startsWith("com.dragon.read.ad.")
                || className.startsWith("com.dragon.read.component.audio.impl.ui.ad.")
                || className.startsWith("com.bytedance.android.ad.sdk.impl.video.")
                || className.startsWith("com.bytedance.android.ad.sdk.impl.advideo.ui.")
                || className.startsWith("com.bytedance.android.ad.sdk.impl.image.")
                || className.startsWith("com.bytedance.reader_ad.banner_ad.")
                // Red果 7.4.7.32 moved splash views into the shared SS ad SDK.
                || className.startsWith("com.ss.android.ad.splash."));
    }
}
