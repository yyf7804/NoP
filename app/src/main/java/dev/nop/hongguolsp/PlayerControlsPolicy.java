package dev.nop.hongguolsp;

/** One countdown per uninterrupted run of the current episode, independent of layout passes. */
final class PlayerControlsPolicy {
    private static final long DELAY_MS = 1000;
    private String videoId;
    private long hideAt;

    void reset() {
        videoId = null;
        hideAt = 0;
    }

    // A missing or paused current player must never be hidden by an earlier timer.
    long update(String playingVideoId, long now) {
        if (playingVideoId == null || playingVideoId.isEmpty()) {
            reset();
        } else if (!playingVideoId.equals(videoId)) {
            videoId = playingVideoId;
            hideAt = now + DELAY_MS;
        }
        return hideAt;
    }

    boolean canPause(String playingVideoId, long now) {
        return videoId != null && videoId.equals(playingVideoId) && now >= hideAt;
    }
}
