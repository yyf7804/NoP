package dev.nop.hongguolsp;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Adapts the host's immutable sidebar models without an Android or Compose dependency. */
final class SidebarRows {
    static final int ENTRY_TYPE = -0x4E6F50;
    static final String TITLE = "NoP 设置";

    private final Constructor<?> item;
    private final Field type;
    private final Field name;
    private final Field icon;
    private final Field darkIcon;
    private final Integer settingsType;
    private final List<WeakReference<Object>> entries = new ArrayList<>();
    private WeakReference<List<?>> lastRender = new WeakReference<>(null);
    private int insertedAt;

    SidebarRows(Class<?> model, Integer settingsType) throws ReflectiveOperationException {
        this.settingsType = settingsType;
        item = model.getConstructor(Boolean.class, Integer.class, String.class,
                String.class, String.class, String.class);
        type = model.getField("a");
        name = model.getField("b");
        icon = model.getField("d");
        darkIcon = model.getField("e");
    }

    synchronized List<?> insertAfterSettings(List<?> source) throws ReflectiveOperationException {
        if (source == null || source.isEmpty()) {
            return source;
        }
        List<?> previous = lastRender.get();
        if (source == previous || sameRows(source, previous)) {
            return previous;
        }
        int anchor = -1;
        for (int i = 0; i < source.size(); i++) {
            Object row = source.get(i);
            if (!item.getDeclaringClass().isInstance(row)) {
                return source;
            }
            Object id = type.get(row);
            Object title = name.get(row);
            if (Integer.valueOf(ENTRY_TYPE).equals(id) || TITLE.equals(title)) {
                return source;
            }
            boolean settings = settingsType != null
                    ? settingsType.equals(id) : "设置".equals(title);
            if (settings && anchor < 0) {
                anchor = i;
            }
        }
        if (anchor < 0) {
            return source;
        }
        Object settings = source.get(anchor);
        Object entry = item.newInstance(false, ENTRY_TYPE, TITLE, null,
                icon.get(settings), darkIcon.get(settings));
        List<Object> copy = new ArrayList<>(source);
        insertedAt = anchor + 1;
        copy.add(insertedAt, entry);
        lastRender = new WeakReference<>(copy);
        // A previous composition can still dispatch clicks during a refresh.
        for (Iterator<WeakReference<Object>> it = entries.iterator(); it.hasNext();) {
            if (it.next().get() == null) {
                it.remove();
            }
        }
        entries.add(new WeakReference<>(entry));
        return copy;
    }

    // Compose compares list identities. Reuse its last argument only if every source
    // object is still in the same position, including when a list was updated in place.
    private boolean sameRows(List<?> source, List<?> previous) {
        if (previous == null || previous.size() != source.size() + 1) {
            return false;
        }
        for (int i = 0; i < source.size(); i++) {
            if (source.get(i) != previous.get(i < insertedAt ? i : i + 1)) {
                return false;
            }
        }
        return true;
    }

    synchronized boolean owns(Object row) {
        for (WeakReference<Object> entry : entries) {
            if (row != null && entry.get() == row) {
                return true;
            }
        }
        return false;
    }
}
