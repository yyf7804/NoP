package dev.nop.hongguolsp;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Reject the OneStop row before the pager can bind its independent Lynx player. */
final class EpisodeAdFilter {
    private static final Set<Method> INSTALLED_METHODS =
            Collections.synchronizedSet(new HashSet<Method>());

    private EpisodeAdFilter() {
    }

    // EpisodePlayback installs once per adapter class, including after Application.attach.
    static void install(Class<?> adapter) {
        // H2 inserts by episode index. Orientation restoration can call P0 directly.
        // P0 may remove an existing row before calling P4, so filtering at P4 is too late.
        for (String name : new String[] {"H2", "P0"}) {
            try {
                Method method = EpisodeAdPolicy.insertionMethod(adapter, name);
                if (!INSTALLED_METHODS.add(method)) {
                    continue;
                }
                Hooks.hook(method, "episode-ad", chain -> {
                    Object model = chain.getArg(chain.getArgs().size() - 1);
                    if (model == null || !EpisodeAdPolicy.shouldReject(
                            chain.getThisObject().getClass().getName(), model.getClass().getName())) {
                        return chain.proceed();
                    }
                    DiagnosticLog.event("episode-ad", "rejected=" + name
                            + " index=" + chain.getArg(0) + " model=" + model.getClass().getSimpleName());
                    // Use the host's ordinary insertion-rejected path.
                    return false;
                });
            } catch (Throwable error) {
                Hooks.log("[NoP] episode ad filter unavailable at " + name + ": "
                        + error.getClass().getName());
            }
        }
    }
}
