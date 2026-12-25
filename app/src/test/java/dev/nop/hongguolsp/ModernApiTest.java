package dev.nop.hongguolsp;

import org.junit.Test;

import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedModule;

import static org.junit.Assert.*;

public final class ModernApiTest {
    private InputStream resource(String name) {
        InputStream input = getClass().getResourceAsStream("/META-INF/xposed/" + name);
        assertNotNull(name, input);
        return input;
    }

    @Test
    public void moduleMetadataNamesOnePublicModernEntry() throws Exception {
        assertEquals(102, XposedInterface.LIB_API);
        try (InputStream input = resource("java_init.list")) {
            String entry = new String(input.readAllBytes(), StandardCharsets.UTF_8).trim();
            assertEquals(HongguoLspModule.class.getName(), entry);
            assertTrue(Class.forName(entry).getConstructor().newInstance() instanceof XposedModule);
        }
        Properties config = new Properties();
        try (InputStream input = resource("module.prop")) {
            config.load(input);
        }
        assertEquals("102", config.getProperty("minApiVersion"));
        assertEquals("102", config.getProperty("targetApiVersion"));
        assertEquals("protective", config.getProperty("exceptionMode"));
        assertEquals("false", config.getProperty("autoHotReload"));
        assertEquals("true", config.getProperty("staticScope"));
    }

    @Test
    public void scopeAndProcessFilterAgree() throws Exception {
        try (InputStream input = resource("scope.list")) {
            String[] targets = new String(input.readAllBytes(), StandardCharsets.UTF_8).trim().split("\\s+");
            assertEquals(1, targets.length);
            assertEquals(1, new java.util.HashSet<>(Arrays.asList(targets)).size());
            String target = targets[0];
            assertEquals("com.phoenix.read", target);
            assertTrue(HongguoLspModule.acceptsProcess(target));
            assertTrue(HongguoLspModule.acceptsProcess(target + ":player"));
            assertFalse(HongguoLspModule.acceptsProcess(target + ".other"));
            assertFalse(HongguoLspModule.acceptsProcess("android"));
            assertFalse(HongguoLspModule.acceptsProcess(null));
        }
    }

    @Test
    public void observersPreserveOrderAndOriginalResult() throws Throwable {
        List<String> events = new ArrayList<>();
        Object result = new Object();
        Chain original = chain(() -> {
            events.add("host");
            return result;
        });
        Chain next = chain(() -> Hooks.after(c -> events.add("after")).intercept(original));
        assertSame(result, Hooks.before(c -> events.add("before")).intercept(next));
        assertEquals(Arrays.asList("before", "host", "after"), events);
    }

    @Test
    public void failureIsNeverRetriedAndSkipsTheSuccessObserver() {
        AtomicInteger runs = new AtomicInteger();
        IllegalStateException failure = new IllegalStateException("host");
        Chain original = chain(() -> {
            runs.incrementAndGet();
            throw failure;
        });
        assertSame(failure, assertThrows(IllegalStateException.class, () ->
                Hooks.after(c -> fail("success observer called")).intercept(original)));
        assertEquals(1, runs.get());
    }

    private interface Next {
        Object invoke() throws Throwable;
    }

    private static Chain chain(Next next) {
        return (Chain) Proxy.newProxyInstance(Chain.class.getClassLoader(), new Class<?>[] {Chain.class},
                (proxy, method, args) -> {
                    if (!method.getName().equals("proceed") || args != null) {
                        throw new AssertionError(method);
                    }
                    return next.invoke();
                });
    }
}
