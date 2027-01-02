package dev.nop.hongguolsp;

final class AudioFocusPolicy {
    private AudioFocusPolicy() {
    }

    static boolean matchesEpisode(boolean enabled, boolean currentPlayer, int selected, int pager,
            String episodeId, String playerId, boolean inSharedPool) {
        return enabled && currentPlayer && !inSharedPool && selected >= 0 && selected == pager
                && episodeId != null && !episodeId.isEmpty() && episodeId.equals(playerId);
    }

    static boolean shouldPreventDucking(boolean scoped, String helperClass, int gain, int usage,
            int contentType) {
        return scoped && ("hz4.d".equals(helperClass) || "l15.b".equals(helperClass))
                && gain == 1 && usage == 1 && contentType == 2;
    }
}
