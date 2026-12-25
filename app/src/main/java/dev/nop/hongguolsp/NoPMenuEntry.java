package dev.nop.hongguolsp;

import android.app.Activity;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface.HookHandle;

/** Binds the settings entry to the host's Compose sidebar in Hongguo 7.4.7.32. */
final class NoPMenuEntry {
    private static final String MINE = "com.dragon.read.kmp.mine.";
    private static final String MENU_FRAGMENT =
            "com.dragon.read.component.biz.impl.mine.functionpage.HongguoMineFunctionFragment";
    private static final Set<Class<?>> INSTALLED =
            Collections.newSetFromMap(new WeakHashMap<Class<?>, Boolean>());

    private NoPMenuEntry() {
    }

    static synchronized void install(ClassLoader loader) {
        Class<?> page = HostReflection.findClassIfExists(MINE + "sidebar.MineSidebarPageKt", loader);
        if (page == null || INSTALLED.contains(page)) {
            return;
        }
        List<HookHandle> hooks = new ArrayList<>();
        try {
            Class<?> item = HostReflection.findClass(MINE + "model.n", loader);
            Class<?> model = HostReflection.findClass(MINE + "model.l", loader);
            Class<?> listener = HostReflection.findClass(MENU_FRAGMENT + "$b", loader);
            Field events = model.getDeclaredField("a");
            Field owner = listener.getDeclaredField("a");
            events.setAccessible(true);
            owner.setAccessible(true);
            SidebarRows rows = new SidebarRows(item, settingsType(loader));

            // Consume only our own objects before the host clears badges or dispatches links.
            hooks.add(Hooks.hook(model.getDeclaredMethod("p1", item, int.class,
                    HostReflection.findClass(MINE + "sidebar.o", loader)), "menu-click", chain -> {
                if (!rows.owns(chain.getArg(0))) {
                    return chain.proceed();
                }
                try {
                    Object handler = events.get(chain.getThisObject());
                    if (listener.isInstance(handler)) {
                        Object fragment = owner.get(handler);
                        Activity activity = (Activity) HostReflection.callMethod(fragment, "getActivity");
                        if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
                            NoPSettingsPage.show(activity);
                        }
                    }
                } catch (Throwable error) {
                    Hooks.log("[NoP] failed to open settings: " + error);
                }
                return null;
            }));
            hooks.add(Hooks.hook(model.getDeclaredMethod("q1", item, int.class, boolean.class),
                    "menu-report", chain -> rows.owns(chain.getArg(0)) ? null : chain.proceed()));

            // Install rendering last. The controller keeps its original list on refresh.
            hooks.add(Hooks.hook(page.getDeclaredMethod("e", List.class,
                    HostReflection.findClass("kotlin.jvm.functions.Function2", loader),
                    HostReflection.findClass("kotlin.jvm.functions.Function0", loader),
                    HostReflection.findClass("androidx.compose.ui.Modifier", loader),
                    HostReflection.findClass("androidx.compose.runtime.Composer", loader),
                    int.class), "menu-rows", chain -> {
                List<?> original = (List<?>) chain.getArg(0);
                List<?> rendered = rows.insertAfterSettings(original);
                if (rendered == original) {
                    return chain.proceed();
                }
                Object[] args = chain.getArgs().toArray();
                args[0] = rendered;
                return chain.proceed(args);
            }));
            INSTALLED.add(page);
            Hooks.log("[NoP] native sidebar settings entry installed");
        } catch (Throwable error) {
            for (HookHandle hook : hooks) {
                hook.unhook();
            }
            Hooks.log("[NoP] native sidebar unavailable: " + error);
        }
    }

    private static Integer settingsType(ClassLoader loader) {
        try {
            Class<?> types = HostReflection.findClass("com.dragon.read.rpc.model.MyTabCellType", loader);
            Object settings = HostReflection.getStaticObjectField(types, "Setting");
            return (Integer) HostReflection.callMethod(settings, "getValue");
        } catch (Throwable ignored) {
            return null; // Fall back to the exact Chinese label.
        }
    }
}
