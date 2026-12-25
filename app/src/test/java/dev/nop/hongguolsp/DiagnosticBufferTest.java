package dev.nop.hongguolsp;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public final class DiagnosticBufferTest {
    @Test
    public void emptySnapshotRetainsCaptureTime() {
        DiagnosticBuffer.Snapshot snapshot = buffer().snapshot(42);
        assertEquals(42, snapshot.capturedAt);
        assertTrue(snapshot.entries.isEmpty());
        assertEquals(0, snapshot.droppedEntries);
    }

    @Test
    public void keepsExactlyTenSecondBoundaryAndDropsAnythingOlder() {
        DiagnosticBuffer buffer = buffer();
        buffer.add(0, "player", "old");
        buffer.add(1, "player", "boundary");
        DiagnosticBuffer.Snapshot snapshot = buffer.snapshot(10_001);
        assertEquals(1, snapshot.entries.size());
        assertEquals("boundary", snapshot.entries.get(0).detail);
        assertEquals(0, snapshot.droppedEntries);
    }

    @Test
    public void addingAlsoExpiresOldEventsWithoutCountingOverflow() {
        DiagnosticBuffer buffer = new DiagnosticBuffer(10_000, 1, 20);
        buffer.add(0, "a", "first");
        buffer.add(10_001, "b", "second");
        DiagnosticBuffer.Snapshot snapshot = buffer.snapshot(10_001);
        assertEquals(1, snapshot.entries.size());
        assertEquals("second", snapshot.entries.get(0).detail);
        assertEquals(0, snapshot.droppedEntries);
    }

    @Test
    public void snapshotExpiresTheEntireWindow() {
        DiagnosticBuffer buffer = buffer();
        buffer.add(20, "a", "first");
        buffer.add(30, "a", "second");
        assertTrue(buffer.snapshot(10_031).entries.isEmpty());
    }

    @Test
    public void entryLimitDropsOldestAndCountsEachDrop() {
        DiagnosticBuffer buffer = new DiagnosticBuffer(10_000, 2, 100);
        buffer.add(0, "a", "one");
        buffer.add(1, "a", "two");
        buffer.add(2, "a", "three");
        buffer.add(3, "a", "four");
        DiagnosticBuffer.Snapshot snapshot = buffer.snapshot(3);
        assertEquals(2, snapshot.entries.size());
        assertEquals("three", snapshot.entries.get(0).detail);
        assertEquals("four", snapshot.entries.get(1).detail);
        assertEquals(2, snapshot.droppedEntries);
    }

    @Test
    public void characterBudgetIncludesBothFieldsAndEvictsMultipleEntries() {
        DiagnosticBuffer buffer = new DiagnosticBuffer(10_000, 10, 10);
        buffer.add(0, "a", "12");
        buffer.add(1, "b", "34");
        buffer.add(2, "c", "56");
        buffer.add(3, "xy", "123456");
        DiagnosticBuffer.Snapshot snapshot = buffer.snapshot(3);
        assertEquals(1, snapshot.entries.size());
        assertEquals("xy", snapshot.entries.get(0).category);
        assertEquals(3, snapshot.droppedEntries);
        assertTrue(totalChars(snapshot) <= 10);
    }

    @Test
    public void exactCharacterBudgetRemainsEligible() {
        DiagnosticBuffer buffer = new DiagnosticBuffer(10_000, 10, 6);
        buffer.add(0, "a", "12");
        buffer.add(1, "b", "34");
        DiagnosticBuffer.Snapshot snapshot = buffer.snapshot(1);
        assertEquals(2, snapshot.entries.size());
        assertEquals(6, totalChars(snapshot));
        assertEquals(0, snapshot.droppedEntries);
    }

    @Test
    public void oversizedNewEventIsDroppedWithoutEvictingValidEvents() {
        DiagnosticBuffer buffer = new DiagnosticBuffer(10_000, 2, 5);
        buffer.add(0, "a", "ok");
        buffer.add(1, "large", "entry");
        DiagnosticBuffer.Snapshot snapshot = buffer.snapshot(1);
        assertEquals(1, snapshot.entries.size());
        assertEquals("ok", snapshot.entries.get(0).detail);
        assertEquals(1, snapshot.droppedEntries);
    }

    @Test
    public void expiredEventsReleaseTheirCharacterBudget() {
        DiagnosticBuffer buffer = new DiagnosticBuffer(10_000, 5, 4);
        buffer.add(0, "a", "123");
        buffer.snapshot(10_001);
        buffer.add(10_002, "b", "456");
        DiagnosticBuffer.Snapshot snapshot = buffer.snapshot(10_002);
        assertEquals(1, snapshot.entries.size());
        assertEquals("456", snapshot.entries.get(0).detail);
        assertEquals(0, snapshot.droppedEntries);
    }

    @Test
    public void nullFieldsAreAcceptedAsEmptySingleLineFields() {
        DiagnosticBuffer buffer = buffer();
        buffer.add(-7, null, null);
        DiagnosticBuffer.Entry entry = buffer.snapshot(-7).entries.get(0);
        assertEquals(-7, entry.at);
        assertEquals("", entry.category);
        assertEquals("", entry.detail);
    }

    @Test
    public void removesLineBreaksControlCharactersAndRepeatedWhitespace() {
        DiagnosticBuffer buffer = buffer();
        buffer.add(0, " \r\nplayer\t  state\u0000 ", "\nfirst\r\nsecond\u2028third\u2029\tlast  ");
        DiagnosticBuffer.Entry entry = buffer.snapshot(0).entries.get(0);
        assertEquals("player state", entry.category);
        assertEquals("first second third last", entry.detail);
    }

    @Test
    public void truncatesCategoryAndDetailToTheirIndependentLimits() {
        DiagnosticBuffer buffer = buffer();
        buffer.add(0, repeat('c', 80), repeat('d', 2200));
        DiagnosticBuffer.Entry entry = buffer.snapshot(0).entries.get(0);
        assertEquals(48, entry.category.length());
        assertEquals(1800, entry.detail.length());
        assertEquals(0, buffer.snapshot(0).droppedEntries);
    }

    @Test
    public void truncationDoesNotLeaveHalfAnEmojiOrTrailingWhitespace() {
        DiagnosticBuffer buffer = buffer();
        buffer.add(0, repeat('a', 47) + "\uD83D\uDE00", repeat('b', 1799) + "  tail");
        DiagnosticBuffer.Entry entry = buffer.snapshot(0).entries.get(0);
        assertEquals(repeat('a', 47), entry.category);
        assertEquals(repeat('b', 1799), entry.detail);
    }

    @Test
    public void negativeClockOriginsUseTheSameInclusiveWindow() {
        DiagnosticBuffer buffer = buffer();
        buffer.add(-20_000, "a", "first");
        assertEquals(1, buffer.snapshot(-10_000).entries.size());
        assertTrue(buffer.snapshot(-9_999).entries.isEmpty());
    }

    @Test
    public void backwardsClockIsClampedForAddsAndSnapshots() {
        DiagnosticBuffer buffer = buffer();
        buffer.add(-10, "a", "first");
        buffer.snapshot(20);
        buffer.add(-100, "b", "second");
        DiagnosticBuffer.Snapshot snapshot = buffer.snapshot(-1_000);
        assertEquals(20, snapshot.capturedAt);
        assertEquals(-10, snapshot.entries.get(0).at);
        assertEquals(20, snapshot.entries.get(1).at);
    }

    @Test
    public void clockExtremesDoNotOverflowCutoff() {
        DiagnosticBuffer buffer = buffer();
        buffer.add(Long.MIN_VALUE, "a", "minimum");
        assertEquals(1, buffer.snapshot(Long.MIN_VALUE + 10_000).entries.size());
        assertTrue(buffer.snapshot(Long.MIN_VALUE + 10_001).entries.isEmpty());
        buffer.add(Long.MAX_VALUE - 10_000, "b", "maximum");
        assertEquals(1, buffer.snapshot(Long.MAX_VALUE).entries.size());
    }

    @Test
    public void snapshotIsImmutableAndFrozenAcrossLaterMutations() {
        DiagnosticBuffer buffer = new DiagnosticBuffer(10_000, 1, 100);
        buffer.add(0, "a", "first");
        DiagnosticBuffer.Snapshot frozen = buffer.snapshot(0);
        try {
            frozen.entries.clear();
            fail("Snapshot entries must be immutable");
        } catch (UnsupportedOperationException expected) {
            // Expected: snapshots never expose the live deque.
        }
        buffer.add(1, "b", "second");
        buffer.clear();
        assertEquals(0, frozen.capturedAt);
        assertEquals(1, frozen.entries.size());
        assertEquals("first", frozen.entries.get(0).detail);
        assertEquals(0, frozen.droppedEntries);
    }

    @Test
    public void clearResetsEntriesOverflowBudgetAndClockOrigin() {
        DiagnosticBuffer buffer = new DiagnosticBuffer(10_000, 1, 2);
        buffer.add(100, "a", "1");
        buffer.add(101, "b", "2");
        assertEquals(1, buffer.snapshot(101).droppedEntries);
        buffer.clear();
        buffer.add(-200, "c", "3");
        DiagnosticBuffer.Snapshot snapshot = buffer.snapshot(-200);
        assertEquals(-200, snapshot.capturedAt);
        assertEquals(-200, snapshot.entries.get(0).at);
        assertEquals(0, snapshot.droppedEntries);
        assertEquals(2, totalChars(snapshot));
    }

    @Test
    public void rejectsNonPositiveLimits() {
        for (long[] limits : new long[][] {{0, 1, 1}, {-1, 1, 1}, {1, 0, 1},
                {1, -1, 1}, {1, 1, 0}, {1, 1, -1}}) {
            try {
                new DiagnosticBuffer(limits[0], (int) limits[1], (int) limits[2]);
                fail("Non-positive limits should be rejected");
            } catch (IllegalArgumentException expected) {
                // Expected: no unbounded or impossible buffers.
            }
        }
    }

    @Test
    public void concurrentAddsAndSnapshotsPreserveBoundsAndOverflowCount() throws Exception {
        DiagnosticBuffer buffer = new DiagnosticBuffer(10_000, 7, 21);
        ExecutorService executor = Executors.newFixedThreadPool(5);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> tasks = new ArrayList<>();
        try {
            for (int writer = 0; writer < 4; writer++) {
                tasks.add(executor.submit(() -> {
                    start.await();
                    for (int index = 0; index < 100; index++) {
                        buffer.add(1, "a", "12");
                    }
                    return null;
                }));
            }
            tasks.add(executor.submit(() -> {
                start.await();
                for (int index = 0; index < 100; index++) {
                    DiagnosticBuffer.Snapshot snapshot = buffer.snapshot(1);
                    assertTrue(snapshot.entries.size() <= 7);
                    assertTrue(totalChars(snapshot) <= 21);
                }
                return null;
            }));
            start.countDown();
            for (Future<?> task : tasks) {
                task.get(5, TimeUnit.SECONDS);
            }
            DiagnosticBuffer.Snapshot snapshot = buffer.snapshot(1);
            assertEquals(7, snapshot.entries.size());
            assertEquals(393, snapshot.droppedEntries);
            assertEquals(21, totalChars(snapshot));
            assertFalse(snapshot.entries.isEmpty());
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    private static DiagnosticBuffer buffer() {
        return new DiagnosticBuffer(10_000, 20, 10_000);
    }

    private static int totalChars(DiagnosticBuffer.Snapshot snapshot) {
        int count = 0;
        for (DiagnosticBuffer.Entry entry : snapshot.entries) {
            count += entry.category.length() + entry.detail.length();
        }
        return count;
    }

    private static String repeat(char value, int count) {
        StringBuilder result = new StringBuilder(count);
        for (int index = 0; index < count; index++) {
            result.append(value);
        }
        return result.toString();
    }
}
