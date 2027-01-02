package dev.nop.hongguolsp;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Verified playback layouts for the supported host builds. */
final class PlaybackHost {
    private static final String BASE =
            "com.dragon.read.component.shortvideo.impl.v2.view.adapter.";
    static final Profile LEGACY = new Profile(BASE + "a", "sc5.y", "ed5.x",
            "D", "B", "S3", "p3", "E3", "L0", "W2", "w4", "T1", "x2", "q5", "n",
            "s", "p", "W", "U", "Z", "g0", "W", "hz4.d", "U", "d",
            new String[] {"o", "y", "e", "resume"});
    static final Profile CURRENT = new Profile(BASE + "AbsDataAdapter", "if5.f0", "uf5.c0",
            "F", "D", "Y3", "v3", "J3", "T0", "Y2", "E4", "U1", "T2", "D5", "f",
            "b", "g0", "D", "V", "v", "w0", "X", "l15.b", "y", "T",
            new String[] {"n0", "f0", "p0", "Y", "resume"});

    private static final Profile[] PROFILES = {CURRENT, LEGACY};
    private static final Map<Class<?>, Profile> ADAPTERS = new WeakHashMap<>();

    private PlaybackHost() {
    }

    static synchronized Profile adapter(Object adapter) {
        Class<?> type = adapter.getClass();
        Profile cached = ADAPTERS.get(type);
        if (cached != null) {
            return cached;
        }
        for (Class<?> base = type; base != null; base = base.getSuperclass()) {
            for (Profile profile : PROFILES) {
                if (profile.adapterClass.equals(base.getName()) && profile.supportsAdapter(base)) {
                    ADAPTERS.put(type, profile);
                    return profile;
                }
            }
        }
        throw new IllegalArgumentException("Unsupported episode adapter " + type.getName());
    }

    static Profile player(Object player) {
        for (Class<?> type = player.getClass(); type != null; type = type.getSuperclass()) {
            for (Profile profile : PROFILES) {
                if (profile.playerClass.equals(type.getName())) {
                    return profile;
                }
            }
        }
        throw new IllegalArgumentException("Unsupported episode player " + player.getClass().getName());
    }

    static List<Profile> available(ClassLoader loader) {
        List<Profile> found = new ArrayList<>();
        for (Profile profile : PROFILES) {
            Class<?> type = HostReflection.findClassIfExists(profile.adapterClass, loader);
            if (type != null && profile.supportsAdapter(type) && profile.supportsPlayer(loader)) {
                found.add(profile);
            }
        }
        return found;
    }

    static final class Profile {
        final String adapterClass, playerClass, deferredClass;
        final String position, lazy, videoId, currentPlayer, handler, holder;
        final String next, selected, setBackground, background, toggle, pause;
        final String playerVideoId, shared, state, withoutSurface, setWithoutSurface;
        final String requestFocus, focusHelper, focusHelperClass, engineCreated, getState;
        final String[] starts;

        Profile(String adapterClass, String playerClass, String deferredClass,
                String position, String lazy, String videoId, String currentPlayer, String handler,
                String holder, String next, String selected, String setBackground, String background,
                String toggle, String pause, String playerVideoId, String shared, String state,
                String withoutSurface, String setWithoutSurface, String requestFocus,
                String focusHelper, String focusHelperClass, String engineCreated,
                String getState, String[] starts) {
            this.adapterClass = adapterClass;
            this.playerClass = playerClass;
            this.deferredClass = deferredClass;
            this.position = position;
            this.lazy = lazy;
            this.videoId = videoId;
            this.currentPlayer = currentPlayer;
            this.handler = handler;
            this.holder = holder;
            this.next = next;
            this.selected = selected;
            this.setBackground = setBackground;
            this.background = background;
            this.toggle = toggle;
            this.pause = pause;
            this.playerVideoId = playerVideoId;
            this.shared = shared;
            this.state = state;
            this.withoutSurface = withoutSurface;
            this.setWithoutSurface = setWithoutSurface;
            this.requestFocus = requestFocus;
            this.focusHelper = focusHelper;
            this.focusHelperClass = focusHelperClass;
            this.engineCreated = engineCreated;
            this.getState = getState;
            this.starts = starts;
        }

        List<Class<?>> adapters(ClassLoader loader) {
            Class<?> base = HostReflection.findClass(adapterClass, loader);
            List<Class<?>> types = new ArrayList<>();
            types.add(base);
            String[] names = this == CURRENT
                    ? new String[] {BASE + "d", BASE + "e", "com.dragon.read.component.shortvideo.impl.fullscreen.k0"}
                    : new String[] {BASE + "e", BASE + "f", "com.dragon.read.component.shortvideo.impl.fullscreen.d"};
            for (String name : names) {
                Class<?> type = HostReflection.findClassIfExists(name, loader);
                if (type != null && base.isAssignableFrom(type)) {
                    types.add(type);
                }
            }
            return types;
        }

        AutoNextPolicy transition(Object adapter, int target) {
            int from = HostReflection.getIntField(adapter, position);
            int count = (Integer) HostReflection.callMethod(adapter, "getItemCount");
            if (target < 0 || target >= count || from < 0 || from >= count) {
                return null;
            }
            return AutoNextPolicy.forRequest(from, target, count,
                    (String) HostReflection.callMethod(adapter, videoId, from),
                    (String) HostReflection.callMethod(adapter, videoId, target));
        }

        boolean matchesTarget(Object adapter, Object candidate, AutoNextPolicy pending) {
            return pending != null && candidate != null
                    && HostReflection.getIntField(adapter, position) == pending.target
                    && pending.videoId.equals(HostReflection.callMethod(adapter, videoId, pending.target))
                    && HostReflection.callMethod(adapter, currentPlayer) == candidate;
        }

        boolean supportsDeferred(Class<?> type, Class<?> adapter) {
            try {
                return type.getDeclaredField("b").getType() == adapter
                        && type.getDeclaredField("e").getType() == int.class
                        && type.getDeclaredMethod("invoke").getReturnType() != void.class;
            } catch (ReflectiveOperationException | LinkageError missing) {
                return false;
            }
        }

        private boolean supportsPlayer(ClassLoader loader) {
            Class<?> type = HostReflection.findClassIfExists(playerClass, loader);
            if (type == null) {
                return false;
            }
            try {
                return type.getDeclaredField(withoutSurface).getType() == boolean.class
                        && type.getDeclaredMethod(setWithoutSurface, boolean.class).getReturnType() == void.class
                        && type.getDeclaredMethod(playerVideoId).getReturnType() == String.class
                        && type.getDeclaredMethod(shared).getReturnType() == boolean.class
                        && type.getDeclaredMethod(state, int.class, int.class).getReturnType() == void.class;
            } catch (ReflectiveOperationException | LinkageError missing) {
                return false;
            }
        }

        boolean supportsAdapter(Class<?> type) {
            try {
                Field selectedPosition = type.getDeclaredField(position);
                Field backgroundFlag = type.getDeclaredField(background);
                type.getDeclaredField(lazy);
                type.getDeclaredField("k");
                type.getDeclaredField("p");
                Method id = type.getDeclaredMethod(videoId, int.class);
                Method current = type.getDeclaredMethod(currentPlayer);
                type.getDeclaredMethod(handler);
                type.getDeclaredMethod(holder);
                type.getDeclaredMethod(next, int.class, boolean.class);
                type.getDeclaredMethod(this.selected, int.class);
                type.getDeclaredMethod(setBackground, boolean.class);
                return !current.getReturnType().isPrimitive()
                        && selectedPosition.getType() == int.class
                        && backgroundFlag.getType() == boolean.class
                        && id.getReturnType() == String.class;
            } catch (ReflectiveOperationException | LinkageError missing) {
                return false;
            }
        }
    }
}
