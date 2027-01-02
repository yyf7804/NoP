package dev.nop.hongguolsp;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** The episode pager allocates view type numbers dynamically. Match the actual row model. */
final class EpisodeAdPolicy {
    private static final String PORTRAIT =
            "com.dragon.read.component.shortvideo.impl.v2.view.adapter.f";
    private static final String FEED =
            "com.dragon.read.component.shortvideo.impl.v2.view.adapter.e";
    private static final String LANDSCAPE =
            "com.dragon.read.component.shortvideo.impl.fullscreen.d";
    private static final String ONE_STOP =
            "com.bytedance.tomato.onestop.base.model.OneStopAdModel";
    private static final String NATURAL_CARD = ONE_STOP + "$AdRemainNaturalMaterials";
    private static final String LANDSCAPE_CARD =
            "com.dragon.read.ad.onestop.serieslandscape.model.LandscapeOneStopAdModel";

    private EpisodeAdPolicy() {
    }

    static boolean shouldReject(String adapterClass, String modelClass) {
        // The landscape wrapper also appears in the portrait adapter on wide screens.
        return (PORTRAIT.equals(adapterClass) || FEED.equals(adapterClass)
                || LANDSCAPE.equals(adapterClass)
                || "com.dragon.read.component.shortvideo.impl.v2.view.adapter.d".equals(adapterClass)
                || "com.dragon.read.component.shortvideo.impl.fullscreen.k0".equals(adapterClass))
                && (NATURAL_CARD.equals(modelClass) || LANDSCAPE_CARD.equals(modelClass)
                || ONE_STOP.equals(modelClass));
    }

    static Method insertionMethod(Class<?> adapter, String name) throws NoSuchMethodException {
        Class<?> type = adapter;
        boolean indexed = "H2".equals(name) || "B2".equals(name);
        if (!indexed && !"P0".equals(name) && !"X0".equals(name)) {
            throw new NoSuchMethodException(name);
        }
        Method method = null;
        while (type != null && method == null) {
            try {
                method = indexed
                        ? type.getDeclaredMethod(name, int.class, int.class, Object.class)
                        : type.getDeclaredMethod(name, int.class, int.class, String.class, Object.class);
            } catch (NoSuchMethodException ignored) {
                type = type.getSuperclass();
            }
        }
        if (method == null) {
            throw new NoSuchMethodException(name);
        }
        if (Modifier.isStatic(method.getModifiers()) || Modifier.isAbstract(method.getModifiers())
                || method.getReturnType() != boolean.class) {
            throw new NoSuchMethodException(name);
        }
        return method;
    }
}
