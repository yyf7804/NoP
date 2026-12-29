package dev.nop.hongguolsp;

import java.lang.ref.WeakReference;

/** Reversible player and engine options, rechecked without repeatedly writing unchanged values. */
final class BackgroundAudioMode {
    private WeakReference<Object> player = new WeakReference<>(null);
    private WeakReference<Object> engine = new WeakReference<>(null);
    private boolean originalWithoutSurface;
    private boolean originalRadio;
    private boolean radioApplied;

    boolean enable(Object next, boolean handlerRadio) {
        if (next == null) {
            throw new IllegalArgumentException("Missing current player");
        }
        if (player.get() != next) {
            restore();
            originalWithoutSurface = HostReflection.getBooleanField(next, "U");
            player = new WeakReference<>(next);
        }
        boolean changed = false;
        if (!HostReflection.getBooleanField(next, "U")) {
            HostReflection.callMethod(next, "Z", true);
            changed = true;
        }
        Object current = HostReflection.getObjectField(next, "h");
        if (current == null) {
            return changed;
        }
        Object option = radioOption(current);
        if (engine.get() != current) {
            // Engine recreation does not change the player's original surface policy.
            engine = new WeakReference<>(current);
            originalRadio = ScreenOffPolicy.originalRadio(option, handlerRadio);
            radioApplied = false;
        }
        // Some TTVideoEngine builds keep reporting option 480 as 0 after the
        // host setter succeeds. Rewriting it on each 45-second screen-off check
        // makes the host abandon and reacquire audio focus repeatedly. An
        // explicit host setRadioMode(false) clears radioApplied in the hook,
        // and engine replacement resets it above, so those cases still retry.
        if (!radioApplied && (Integer.valueOf(0).equals(option)
                || !Integer.valueOf(1).equals(option))) {
            HostReflection.callMethod(next, "setRadioMode", true);
            radioApplied = true;
            changed = true;
        }
        return changed;
    }

    void markRadioDisabled(Object current) {
        if (current != null && player.get() == current) {
            // An explicit host write is reliable even when this engine cannot read the option.
            radioApplied = false;
        }
    }

    void restore() {
        Object previous = player.get();
        Object previousEngine = engine.get();
        boolean withoutSurface = originalWithoutSurface;
        boolean radio = originalRadio;
        boolean applied = radioApplied;
        player.clear();
        engine.clear();
        radioApplied = false;
        if (previous == null) {
            return;
        }
        try {
            if (HostReflection.getBooleanField(previous, "U") != withoutSurface) {
                HostReflection.callMethod(previous, "Z", withoutSurface);
            }
        } finally {
            // Never restore an old engine's baseline onto an unobserved replacement.
            if (previousEngine != null
                    && HostReflection.getObjectField(previous, "h") == previousEngine) {
                Object option = radioOption(previousEngine);
                boolean known = Integer.valueOf(0).equals(option) || Integer.valueOf(1).equals(option);
                if ((known && !Integer.valueOf(radio ? 1 : 0).equals(option))
                        || (!known && applied && !radio)) {
                    HostReflection.callMethod(previous, "setRadioMode", radio);
                }
            }
        }
    }

    private static Object radioOption(Object current) {
        try {
            return HostReflection.callMethod(current, "getIntOption", 480);
        } catch (RuntimeException | LinkageError ignored) {
            // Some engine implementations do not expose option reads. Apply once per engine.
            return null;
        }
    }
}
