package dev.nop.hongguolsp;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public final class SidebarRowsTest {
    // Minimal public fields and constructor used by the sidebar binding.
    public static final class Row {
        public final Integer a;
        public final String b, c, d, e;
        public final Boolean f;

        public Row(Boolean badge, Integer type, String title, String link,
                String light, String dark) {
            a = type;
            b = title;
            c = link;
            d = light;
            e = dark;
            f = badge;
        }
    }

    private final Row settings = new Row(true, 8, "设置", "settings", "gear", "gear-dark");
    private final Row other = new Row(false, 11, "其他", "other", null, null);
    private final SidebarRows rows;

    public SidebarRowsTest() throws ReflectiveOperationException {
        rows = new SidebarRows(Row.class, 8);
    }

    @Test
    public void insertsAfterSettingsWithoutChangingTheSource() throws Exception {
        List<Row> source = Collections.unmodifiableList(Arrays.asList(other, settings, other));
        List<?> result = rows.insertAfterSettings(source);
        assertEquals(3, source.size());
        assertEquals(4, result.size());
        assertSame(other, result.get(0));
        assertSame(settings, result.get(1));
        assertSame(other, result.get(3));
        Row added = (Row) result.get(2);
        assertEquals("NoP 设置", added.b);
        assertNotEquals(settings.a, added.a);
        assertEquals(settings.d, added.d);
        assertEquals(settings.e, added.e);
        assertNull(added.c);
        assertFalse(added.f);
        assertTrue(settings.f);
    }

    @Test
    public void reusesAnUnchangedRenderAndDoesNotInsertTwice() throws Exception {
        List<Row> source = Arrays.asList(settings, other);
        List<?> result = rows.insertAfterSettings(source);
        assertSame(result, rows.insertAfterSettings(source));
        assertSame(result, rows.insertAfterSettings(result));
        List<?> copy = new ArrayList<>(result);
        assertSame(copy, rows.insertAfterSettings(copy));
    }

    @Test
    public void refreshUpdatesTheAnchorAndIconsWithoutInvalidatingPendingClicks() throws Exception {
        List<Row> source = new ArrayList<>(Arrays.asList(settings, other));
        Object old = rows.insertAfterSettings(source).get(1);
        Collections.reverse(source);
        Row replacement = new Row(false, 8, "Settings", null, "new", null);
        source.set(1, replacement);
        List<?> result = rows.insertAfterSettings(source);
        assertSame(other, result.get(0));
        assertSame(replacement, result.get(1));
        Row current = (Row) result.get(2);
        assertEquals("new", current.d);
        assertNull(current.e);
        assertTrue(rows.owns(current));
        assertTrue(rows.owns(old));
    }

    @Test
    public void onlyTheInjectedObjectCanOpenTheModule() throws Exception {
        Row added = (Row) rows.insertAfterSettings(Collections.singletonList(settings)).get(1);
        assertTrue(rows.owns(added));
        assertFalse(rows.owns(settings));
        assertFalse(rows.owns(null));
        assertFalse(rows.owns(new Row(added.f, added.a, added.b, added.c, added.d, added.e)));
    }

    @Test
    public void conflictingIdOrNameLeavesAllNativeRowsAlone() throws Exception {
        for (Row nativeRow : Arrays.asList(
                new Row(false, SidebarRows.ENTRY_TYPE, "其他", null, null, null),
                new Row(false, 47, SidebarRows.TITLE, null, null, null))) {
            List<Row> source = Arrays.asList(settings, nativeRow);
            assertSame(source, rows.insertAfterSettings(source));
            assertFalse(rows.owns(nativeRow));
        }
    }

    @Test
    public void emptyMissingOrUnexpectedDataPassesThrough() throws Exception {
        assertNull(rows.insertAfterSettings(null));
        for (List<?> source : Arrays.asList(Collections.emptyList(), Collections.singletonList(other),
                Arrays.asList(settings, null), Arrays.asList("wrong model", settings))) {
            assertSame(source, rows.insertAfterSettings(source));
        }
    }

    @Test
    public void knownSettingTypeTakesPrecedenceOverText() throws Exception {
        Row wrong = new Row(false, 91, "设置", null, null, null);
        Row renamed = new Row(true, 8, "应用设置", "native", null, null);
        List<?> result = rows.insertAfterSettings(Arrays.asList(wrong, renamed));
        assertSame(renamed, result.get(1));
        assertTrue(rows.owns(result.get(2)));
    }

    @Test
    public void exactChineseLabelIsFallbackWhenTypeLookupFails() throws Exception {
        SidebarRows fallback = new SidebarRows(Row.class, null);
        Row partial = new Row(false, null, "播放设置", null, null, null);
        List<?> result = fallback.insertAfterSettings(Arrays.asList(partial, settings, other));
        assertTrue(fallback.owns(result.get(2)));
        assertSame(other, result.get(3));
    }
}
