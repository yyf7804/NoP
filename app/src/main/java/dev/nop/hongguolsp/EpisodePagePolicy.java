package dev.nop.hongguolsp;

/** Explicit player screens; shared player implementations also run in home previews. */
final class EpisodePagePolicy {
    private EpisodePagePolicy() {
    }

    static boolean isEpisodeActivity(String className) {
        return "com.dragon.read.component.shortvideo.impl.ShortSeriesActivity".equals(className)
                || "com.dragon.read.component.shortvideo.impl.fullscreen.ShortSeriesLandActivity"
                .equals(className);
    }

    static boolean allowsBackgroundPlayback(boolean enabled, boolean episodeActivity) {
        return enabled && episodeActivity;
    }
}
