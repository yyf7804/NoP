package dev.nop.hongguolsp;

/** Only assist a real video transition chosen by the host. Never compute a next index. */
final class AutoNextPolicy {
    final int from;
    final int target;
    final String videoId;

    private AutoNextPolicy(int from, int target, String videoId) {
        this.from = from;
        this.target = target;
        this.videoId = videoId;
    }

    static AutoNextPolicy forRequest(int from, int target, int count, String currentId,
            String targetId) {
        if (from < 0 || target < 0 || from >= count || target >= count || from == target
                || currentId == null || currentId.isEmpty() || targetId == null
                || targetId.isEmpty() || currentId.equals(targetId)) {
            return null;
        }
        return new AutoNextPolicy(from, target, targetId);
    }

    boolean matches(int pagerPosition, int adapterPosition, String currentTargetId) {
        return pagerPosition == target && videoId.equals(currentTargetId)
                && (adapterPosition == from || adapterPosition == target);
    }
}
