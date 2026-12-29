package dev.nop.hongguolsp;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import io.github.libxposed.api.XposedInterface.Chain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

public final class EpisodeAudioFocusTest {
    @Test
    public void requestScopeExistsOnlyDuringOneSynchronousProceedAndPreservesResult() throws Throwable {
        Object player = new Object();
        Object result = new Object();
        AtomicInteger calls = new AtomicInteger();
        assertNull(EpisodeAudioFocus.requestingPlayer());
        assertSame(result, EpisodeAudioFocus.withRequestScope(player, chain(() -> {
            calls.incrementAndGet();
            assertSame(player, EpisodeAudioFocus.requestingPlayer());
            return result;
        })));
        assertEquals(1, calls.get());
        assertNull(EpisodeAudioFocus.requestingPlayer());
    }

    @Test
    public void nestedDifferentPlayerRestoresOuterScope() throws Throwable {
        Object outer = new Object();
        Object inner = new Object();
        Object innerResult = new Object();
        assertNull(EpisodeAudioFocus.requestingPlayer());
        EpisodeAudioFocus.withRequestScope(outer, chain(() -> {
            assertSame(outer, EpisodeAudioFocus.requestingPlayer());
            assertSame(innerResult, EpisodeAudioFocus.withRequestScope(inner, chain(() -> {
                assertSame(inner, EpisodeAudioFocus.requestingPlayer());
                return innerResult;
            })));
            assertSame(outer, EpisodeAudioFocus.requestingPlayer());
            return null;
        }));
        assertNull(EpisodeAudioFocus.requestingPlayer());
    }

    @Test
    public void nestedNullMasksAndThenRestoresOuterScope() throws Throwable {
        Object outer = new Object();
        assertNull(EpisodeAudioFocus.requestingPlayer());
        EpisodeAudioFocus.withRequestScope(outer, chain(() -> {
            assertSame(outer, EpisodeAudioFocus.requestingPlayer());
            EpisodeAudioFocus.withRequestScope(null, chain(() -> {
                assertNull(EpisodeAudioFocus.requestingPlayer());
                return null;
            }));
            assertSame(outer, EpisodeAudioFocus.requestingPlayer());
            return null;
        }));
        assertNull(EpisodeAudioFocus.requestingPlayer());
    }

    @Test
    public void hostFailureIsNotRetriedAndCleansScope() {
        Object player = new Object();
        AtomicInteger calls = new AtomicInteger();
        IllegalStateException failure = new IllegalStateException("host");
        assertNull(EpisodeAudioFocus.requestingPlayer());
        assertSame(failure, assertThrows(IllegalStateException.class, () ->
                EpisodeAudioFocus.withRequestScope(player, chain(() -> {
                    calls.incrementAndGet();
                    assertSame(player, EpisodeAudioFocus.requestingPlayer());
                    throw failure;
                }))));
        assertEquals(1, calls.get());
        assertNull(EpisodeAudioFocus.requestingPlayer());
    }

    @Test
    public void nestedFailureRestoresOuterScope() throws Throwable {
        Object outer = new Object();
        Object inner = new Object();
        IllegalStateException failure = new IllegalStateException("inner");
        EpisodeAudioFocus.withRequestScope(outer, chain(() -> {
            assertSame(failure, assertThrows(IllegalStateException.class, () ->
                    EpisodeAudioFocus.withRequestScope(inner, chain(() -> {
                        assertSame(inner, EpisodeAudioFocus.requestingPlayer());
                        throw failure;
                    }))));
            assertSame(outer, EpisodeAudioFocus.requestingPlayer());
            return null;
        }));
        assertNull(EpisodeAudioFocus.requestingPlayer());
    }

    @Test
    public void simultaneousThreadsHaveIndependentScopes() throws Throwable {
        Object mainPlayer = new Object();
        Object workerPlayer = new Object();
        AtomicReference<Throwable> workerFailure = new AtomicReference<>();
        assertNull(EpisodeAudioFocus.requestingPlayer());
        EpisodeAudioFocus.withRequestScope(mainPlayer, chain(() -> {
            Thread worker = new Thread(() -> {
                try {
                    assertNull(EpisodeAudioFocus.requestingPlayer());
                    EpisodeAudioFocus.withRequestScope(workerPlayer, chain(() -> {
                        assertSame(workerPlayer, EpisodeAudioFocus.requestingPlayer());
                        return null;
                    }));
                    assertNull(EpisodeAudioFocus.requestingPlayer());
                } catch (Throwable failure) {
                    workerFailure.set(failure);
                }
            }, "episode-audio-focus-test");
            worker.start();
            worker.join(5000);
            assertFalse("Worker did not complete", worker.isAlive());
            assertNull(workerFailure.get());
            assertSame(mainPlayer, EpisodeAudioFocus.requestingPlayer());
            return null;
        }));
        assertNull(EpisodeAudioFocus.requestingPlayer());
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
