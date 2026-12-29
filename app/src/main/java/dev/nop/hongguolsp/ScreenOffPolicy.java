package dev.nop.hongguolsp;

/** The selected position and player must still describe the same episode. */
final class ScreenOffPolicy {
    private ScreenOffPolicy() {
    }

    static boolean allowsAudioOnly(boolean interactive, boolean pictureInPicture, boolean multiWindow) {
        return !interactive || (!pictureInPicture && !multiWindow);
    }

    static boolean shouldHoldCpu(boolean backgroundEpisode, boolean interactive,
            boolean selectedPlaying) {
        return backgroundEpisode && !interactive && selectedPlaying;
    }

    static boolean matches(int selected, int pager, String episodeId, String playerId,
            boolean playing, boolean inSharedPool) {
        return playing && !inSharedPool && selected >= 0 && selected == pager
                && episodeId != null && !episodeId.isEmpty() && episodeId.equals(playerId);
    }

    static boolean originalRadio(Object option, boolean handlerDefault) {
        if (Integer.valueOf(1).equals(option)) {
            return true;
        }
        if (Integer.valueOf(0).equals(option)) {
            return false;
        }
        return handlerDefault;
    }
}
