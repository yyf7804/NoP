package dev.nop.hongguolsp;

import org.junit.Test;

import java.net.URL;
import java.net.URLClassLoader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class HostReflectionTest {
    private static boolean initialized;

    private static final class OptionalType {
        static {
            initialized = true;
        }
    }

    private interface Lazy {
        default boolean isInitialized() { return true; }
    }

    private static class Base implements Lazy {
        private static final Object Setting = new Object();
        private final int D;
        private boolean x2;
        private final Object itemView = new Object();

        Base(int index) { D = index; }
        private void T1(boolean on) { x2 = on; }
        private int S3(int index) { return D + index; }
        private int S3(boolean ignored) { return -1; }
        public String getValue() { return "base"; }
    }

    private static final class Adapter extends Base {
        Adapter(int index) { super(index); }
        @Override public String getValue() { return "current"; }
        private String getData(Integer index) { return "boxed"; }
        private String getData(int index) { return "primitive"; }
        private int getData() { return 7; }
        private void fail() { throw new UnsupportedOperationException(); }
    }

    @Test
    public void loadsWithoutRunningStaticInitializers() {
        String name = OptionalType.class.getName();
        ClassLoader loader = getClass().getClassLoader();
        assertSame(OptionalType.class, HostReflection.findClassIfExists(name, loader));
        assertSame(OptionalType.class, HostReflection.findClass(name, loader));
        assertFalse(initialized);
    }

    @Test
    public void distinguishesOptionalAndRequiredLookups() {
        String name = "nonexistent.host.Adapter";
        assertNull(HostReflection.findClassIfExists(name, getClass().getClassLoader()));
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> HostReflection.findClass(name, getClass().getClassLoader()));
        assertTrue(failure.getCause() instanceof ClassNotFoundException);
        assertSame(String.class, HostReflection.findClass("java.lang.String", null));
    }

    @Test
    public void readsInheritedFieldsOnEachReceiver() {
        Adapter first = new Adapter(13);
        Adapter second = new Adapter(27);
        assertEquals(13, HostReflection.getIntField(first, "D"));
        assertEquals(27, HostReflection.getObjectField(second, "D"));
        assertNotSame(HostReflection.getObjectField(first, "itemView"),
                HostReflection.getObjectField(second, "itemView"));
        assertSame(Base.Setting, HostReflection.getStaticObjectField(Adapter.class, "Setting"));
    }

    @Test
    public void invokesInheritedAndOverriddenMethods() {
        Adapter adapter = new Adapter(7);
        assertEquals("current", HostReflection.callMethod(adapter, "getValue"));
        assertEquals(true, HostReflection.callMethod(adapter, "isInitialized"));
        assertFalse(HostReflection.getBooleanField(adapter, "x2"));
        assertNull(HostReflection.callMethod(adapter, "T1", true));
        assertTrue(HostReflection.getBooleanField(adapter, "x2"));
    }

    @Test
    public void resolvesOverloadsByArgumentTypeAndArity() {
        Adapter adapter = new Adapter(7);
        assertEquals(8, HostReflection.callMethod(adapter, "S3", 1));
        assertEquals(-1, HostReflection.callMethod(adapter, "S3", false));
        assertEquals(9, HostReflection.callMethod(adapter, "S3", new Object[] {2}));
        assertEquals("boxed", HostReflection.callMethod(adapter, "getData", 3));
        assertEquals(7, HostReflection.callMethod(adapter, "getData"));
    }

    @Test
    public void preservesLookupAndInvocationFailures() {
        Adapter adapter = new Adapter(1);
        assertTrue(assertThrows(IllegalStateException.class,
                () -> HostReflection.getObjectField(adapter, "absent")).getCause()
                instanceof NoSuchFieldException);
        assertTrue(assertThrows(IllegalStateException.class,
                () -> HostReflection.callMethod(adapter, "T1", 1)).getCause()
                instanceof NoSuchMethodException);
        assertTrue(assertThrows(IllegalStateException.class,
                () -> HostReflection.callMethod(adapter, "fail")).getCause()
                instanceof UnsupportedOperationException);
    }

    @Test
    public void separatesClassesWithTheSameNameInDifferentLoaders() throws Exception {
        URL classes = Base.class.getProtectionDomain().getCodeSource().getLocation();
        try (URLClassLoader loader = new URLClassLoader(new URL[] {classes}, null)) {
            Class<?> copy = HostReflection.findClass(Base.class.getName(), loader);
            assertNotSame(Base.class, copy);
            assertNotSame(HostReflection.getStaticObjectField(Base.class, "Setting"),
                    HostReflection.getStaticObjectField(copy, "Setting"));
            java.lang.reflect.Constructor<?> constructor = copy.getDeclaredConstructor(int.class);
            constructor.setAccessible(true);
            assertEquals(11, HostReflection.callMethod(new Base(10), "S3", 1));
            assertEquals(21, HostReflection.callMethod(constructor.newInstance(20), "S3", 1));
        }
    }
}
