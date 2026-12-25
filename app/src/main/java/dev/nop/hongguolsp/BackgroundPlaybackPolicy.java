package dev.nop.hongguolsp;

final class BackgroundPlaybackPolicy {
    private BackgroundPlaybackPolicy() {
    }

    static boolean shouldKeepPlaying(boolean hasResumedActivity, boolean backgroundConfirmed,
            boolean ownerExiting, StackTraceElement[] stack) {
        if (hasResumedActivity || !backgroundConfirmed || ownerExiting) {
            return false;
        }

        boolean lifecycleCaller = false;
        for (StackTraceElement frame : stack) {
            String className = frame.getClassName();
            String methodName = frame.getMethodName();

            // Cleanup, user controls and audio focus always take priority over retention.
            if (isAdOrEmbeddedMediaCaller(className) || isExplicitStop(methodName)
                    || className.contains("MediaSession")
                    || className.contains("MediaButton")) {
                return false;
            }

            boolean appLifecycle = className.startsWith("com.dragon.read.")
                    || className.startsWith("com.ss.android.videoshop.");
            boolean frameworkLifecycle = "android.app.Activity".equals(className)
                    || "android.app.Instrumentation".equals(className);
            if ((appLifecycle || frameworkLifecycle) && isBackgroundLifecycle(methodName)) {
                lifecycleCaller = true;
            }
        }
        return lifecycleCaller;
    }

    private static boolean isAdOrEmbeddedMediaCaller(String className) {
        // Embedded Lynx cards play independently of the episode, even with the same engine API.
        return className.startsWith("com.dragon.read.ad.")
                || className.startsWith("com.dragon.read.component.audio.impl.ui.ad.")
                || className.startsWith("com.bytedance.android.ad.sdk.")
                || className.startsWith("com.bytedance.lynx.media.")
                || className.startsWith("com.bytedance.reader_ad.");
    }

    private static boolean isExplicitStop(String methodName) {
        return "onDestroy".equals(methodName) || "onDestroyView".equals(methodName)
                || "onActivityDestroyed".equals(methodName)
                || "onLifeCycleOnDestroy".equals(methodName)
                || "performDestroy".equals(methodName)
                || "onBackPressed".equals(methodName)
                || "onClick".equals(methodName) || "performClick".equals(methodName)
                || "onAudioFocusChange".equals(methodName)
                || "onAudioFocusLoss".equals(methodName)
                || "onCallStateChanged".equals(methodName)
                || "onMediaButtonEvent".equals(methodName);
    }

    private static boolean isBackgroundLifecycle(String methodName) {
        return "onPause".equals(methodName) || "onStop".equals(methodName)
                || "onLifeCycleOnPause".equals(methodName)
                || "onLifeCycleOnStop".equals(methodName)
                || "onEnterBackground".equals(methodName)
                || "onApplicationBackground".equals(methodName)
                || "onScreenOff".equals(methodName)
                || "onTrimMemory".equals(methodName)
                || "performPause".equals(methodName)
                || "performStop".equals(methodName)
                || "callActivityOnPause".equals(methodName)
                || "callActivityOnStop".equals(methodName);
    }
}
