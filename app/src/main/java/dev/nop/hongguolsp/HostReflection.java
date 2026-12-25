package dev.nop.hongguolsp;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Reflection for the host's own classes. Hook registration belongs to libxposed. */
final class HostReflection {
    // Class identity separates host loaders. Never cache receivers, arguments or results.
    private static final Map<List<?>, Field> FIELDS = new ConcurrentHashMap<>();
    private static final Map<List<?>, Method> METHODS = new ConcurrentHashMap<>();

    private HostReflection() {
    }

    static Class<?> findClassIfExists(String name, ClassLoader loader) {
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException | LinkageError missing) {
            return null;
        }
    }

    static Class<?> findClass(String name, ClassLoader loader) {
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException(missing);
        }
    }

    static Object getStaticObjectField(Class<?> owner, String name) {
        return read(owner, null, name);
    }

    static Object getObjectField(Object receiver, String name) {
        return read(receiver.getClass(), receiver, name);
    }

    static int getIntField(Object receiver, String name) {
        return (Integer) getObjectField(receiver, name);
    }

    static boolean getBooleanField(Object receiver, String name) {
        return (Boolean) getObjectField(receiver, name);
    }

    private static Object read(Class<?> owner, Object receiver, String name) {
        List<?> key = Arrays.asList(owner, name);
        Field field = FIELDS.get(key);
        try {
            if (field == null) {
                for (Class<?> type = owner; type != null; type = type.getSuperclass()) {
                    try {
                        field = type.getDeclaredField(name);
                        field.setAccessible(true);
                        FIELDS.put(key, field);
                        break;
                    } catch (NoSuchFieldException ignored) {
                        // Episode adapters inherit private state from their base class.
                    }
                }
                if (field == null) {
                    throw new NoSuchFieldException(owner.getName() + "." + name);
                }
            }
            return field.get(receiver);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    static Object callMethod(Object receiver, String name, Object... args) {
        // All host calls are getters or take one position, option number or switch value.
        if (args.length > 1 || (args.length == 1 && args[0] == null)) {
            throw new IllegalArgumentException("Unsupported host signature for " + name);
        }
        Class<?> owner = receiver.getClass();
        Class<?> argument = args.length == 0 ? void.class : args[0].getClass();
        List<?> key = Arrays.asList(owner, name, argument);
        Method method = METHODS.get(key);
        try {
            if (method == null) {
                method = resolve(owner, name, argument);
                method.setAccessible(true);
                METHODS.put(key, method);
            }
            return method.invoke(receiver, args);
        } catch (InvocationTargetException error) {
            throw new IllegalStateException(owner.getName() + "." + name, error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static Method resolve(Class<?> owner, String name, Class<?> argument)
            throws NoSuchMethodException {
        Class<?>[] signature = argument == void.class ? new Class<?>[0] : new Class<?>[] {argument};
        if (argument == Integer.class || argument == Boolean.class) {
            try {
                return lookup(owner, name, signature);
            } catch (NoSuchMethodException missingBoxedOverload) {
                signature[0] = argument == Integer.class ? int.class : boolean.class;
            }
        }
        return lookup(owner, name, signature);
    }

    private static Method lookup(Class<?> owner, String name, Class<?>[] signature)
            throws NoSuchMethodException {
        try {
            return owner.getMethod(name, signature);
        } catch (NoSuchMethodException missingPublicMethod) {
            for (Class<?> type = owner; type != null; type = type.getSuperclass()) {
                try {
                    return type.getDeclaredMethod(name, signature);
                } catch (NoSuchMethodException ignored) {
                    // Continue up the class hierarchy for non-public implementations.
                }
            }
            throw missingPublicMethod;
        }
    }
}
