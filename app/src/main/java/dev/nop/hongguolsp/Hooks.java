package dev.nop.hongguolsp;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedInterface.Hooker;

/** Process-local registrations. Each feature has its own API 102 id per executable. */
final class Hooks {
    private static volatile XposedInterface framework;

    private Hooks() {
    }

    static void bind(XposedInterface api) {
        framework = api;
    }

    static void log(String message) {
        framework.log(4, "NoP", message);
    }

    interface Action {
        void run(Chain chain) throws Throwable;
    }

    static Hooker before(Action observer) {
        return chain -> {
            observer.run(chain);
            return chain.proceed();
        };
    }

    static Hooker after(Action observer) {
        return chain -> {
            Object result = chain.proceed();
            observer.run(chain);
            return result;
        };
    }

    static HookHandle hook(Executable target, String id, Hooker hooker) {
        return framework.hook(target).setId(id).intercept(hooker);
    }

    static int all(Class<?> type, String name, String id, Hooker hooker) {
        return all(type, name, id, XposedInterface.PRIORITY_DEFAULT, hooker);
    }

    static int all(Class<?> type, String name, String id, int priority, Hooker hooker) {
        int count = 0;
        try {
            for (Method method : type.getDeclaredMethods()) {
                if (!method.getName().equals(name) || Modifier.isAbstract(method.getModifiers())) {
                    continue;
                }
                try {
                    framework.hook(method).setId(id).setPriority(priority).intercept(hooker);
                    count++;
                } catch (RuntimeException error) {
                    log("Cannot hook " + method + ": " + error);
                }
            }
        } catch (LinkageError error) {
            log("Cannot resolve " + type.getName() + "." + name + ": " + error);
        }
        return count;
    }

    static void constructors(Class<?> type, String id, Hooker hooker) {
        try {
            for (Constructor<?> constructor : type.getDeclaredConstructors()) {
                hook(constructor, id, hooker);
            }
        } catch (RuntimeException | LinkageError error) {
            log("Cannot hook constructors of " + type.getName() + ": " + error);
        }
    }
}
