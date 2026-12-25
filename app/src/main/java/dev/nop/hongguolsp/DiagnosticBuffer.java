package dev.nop.hongguolsp;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A bounded recent-event buffer using the caller's monotonic clock. */
final class DiagnosticBuffer {
    private static final int CATEGORY_LIMIT = 48;
    private static final int DETAIL_LIMIT = 1800;

    private final long windowMillis;
    private final int maxEntries;
    private final int maxChars;
    private final ArrayDeque<Entry> entries = new ArrayDeque<>();
    private int characterCount;
    private long droppedEntries;
    private boolean clockInitialized;
    private long lastNow;

    DiagnosticBuffer(long windowMillis, int maxEntries, int maxChars) {
        if (windowMillis <= 0 || maxEntries <= 0 || maxChars <= 0) {
            throw new IllegalArgumentException("Buffer limits must be positive");
        }
        this.windowMillis = windowMillis;
        this.maxEntries = maxEntries;
        this.maxChars = maxChars;
    }

    synchronized void add(long now, String category, String detail) {
        long at = advanceClock(now);
        expire(at);
        String cleanCategory = singleLine(category, CATEGORY_LIMIT);
        String cleanDetail = singleLine(detail, DETAIL_LIMIT);
        int incomingChars = cleanCategory.length() + cleanDetail.length();
        if (incomingChars > maxChars) {
            recordOverflow();
            return;
        }
        while (entries.size() >= maxEntries || characterCount > maxChars - incomingChars) {
            removeOldest();
            recordOverflow();
        }
        entries.addLast(new Entry(at, cleanCategory, cleanDetail));
        characterCount += incomingChars;
    }

    synchronized Snapshot snapshot(long now) {
        long capturedAt = advanceClock(now);
        expire(capturedAt);
        return new Snapshot(capturedAt,
                Collections.unmodifiableList(new ArrayList<>(entries)), droppedEntries);
    }

    synchronized void clear() {
        entries.clear();
        characterCount = 0;
        droppedEntries = 0;
        clockInitialized = false;
        lastNow = 0;
    }

    private long advanceClock(long now) {
        // nanoTime-based clocks may have a negative origin; only ordering matters.
        if (!clockInitialized || now > lastNow) {
            lastNow = now;
            clockInitialized = true;
        }
        return lastNow;
    }

    private void expire(long now) {
        long cutoff = now < Long.MIN_VALUE + windowMillis
                ? Long.MIN_VALUE : now - windowMillis;
        while (!entries.isEmpty() && entries.peekFirst().at < cutoff) {
            removeOldest();
        }
    }

    private void removeOldest() {
        Entry removed = entries.removeFirst();
        characterCount -= removed.category.length() + removed.detail.length();
    }

    private void recordOverflow() {
        if (droppedEntries < Long.MAX_VALUE) {
            droppedEntries++;
        }
    }

    private static String singleLine(String value, int limit) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        StringBuilder result = new StringBuilder(Math.min(value.length(), limit));
        boolean pendingSpace = false;
        for (int index = 0; index < value.length() && result.length() < limit; index++) {
            char next = value.charAt(index);
            if (Character.isISOControl(next) || Character.isWhitespace(next)
                    || Character.isSpaceChar(next)) {
                pendingSpace = result.length() > 0;
                continue;
            }
            if (pendingSpace) {
                if (result.length() + 1 >= limit) {
                    break;
                }
                result.append(' ');
                pendingSpace = false;
            }
            result.append(next);
        }
        // Never leave a dangling UTF-16 high surrogate at the truncation boundary.
        if (result.length() > 0 && Character.isHighSurrogate(result.charAt(result.length() - 1))) {
            result.setLength(result.length() - 1);
        }
        return result.toString();
    }

    static final class Snapshot {
        final long capturedAt;
        final List<Entry> entries;
        final long droppedEntries;

        private Snapshot(long capturedAt, List<Entry> entries, long droppedEntries) {
            this.capturedAt = capturedAt;
            this.entries = entries;
            this.droppedEntries = droppedEntries;
        }
    }

    static final class Entry {
        final long at;
        final String category;
        final String detail;

        private Entry(long at, String category, String detail) {
            this.at = at;
            this.category = category;
            this.detail = detail;
        }
    }
}
