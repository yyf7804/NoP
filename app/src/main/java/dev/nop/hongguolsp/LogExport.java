package dev.nop.hongguolsp;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedInterface.Chain;

/** Exports an already-frozen log through the host's Storage Access Framework picker. */
final class LogExport {
    private static final int REQUEST_CODE = 0x4e50;
    private static final Object LOCK = new Object();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "NoP-log-export");
        thread.setDaemon(true);
        return thread;
    });
    private static boolean installed;
    private static Pending pending;

    private LogExport() {
    }

    static synchronized void install() {
        if (installed) {
            return;
        }
        try {
            installed = Hooks.all(Activity.class, "dispatchActivityResult", "log-export",
                    XposedInterface.PRIORITY_HIGHEST, chain ->
                            consumeResult(chain) ? null : chain.proceed()) > 0;
            if (!installed) {
                recordFailure(new IllegalStateException("Result dispatcher unavailable"));
            }
        } catch (Throwable error) {
            recordFailure(error);
        }
    }

    static void export(Activity activity, String frozenReport) {
        if (activity == null) {
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            WeakReference<Activity> owner = new WeakReference<>(activity);
            MAIN.post(() -> {
                Activity current = owner.get();
                if (current != null) {
                    export(current, frozenReport);
                }
            });
            return;
        }
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        install();
        if (!installed || frozenReport == null) {
            if (frozenReport == null) {
                recordFailure(new IllegalArgumentException("Missing frozen report"));
            }
            toast(activity, "导出失败，请重试");
            return;
        }

        Pending operation = new Pending(activity, frozenReport);
        synchronized (LOCK) {
            if (pending != null) {
                toast(activity, "已有日志正在导出，请稍候");
                return;
            }
            pending = operation;
        }
        String filename = "NoP-log-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
                .format(new Date()) + ".txt";
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, filename);
        try {
            activity.startActivityForResult(intent, REQUEST_CODE);
        } catch (Throwable error) {
            finish(operation, "导出失败，请重试", error);
        }
    }

    static void onActivityDestroyed(Activity activity) {
        Pending operation;
        synchronized (LOCK) {
            operation = pending;
            if (operation == null || operation.owner.get() != activity) {
                return;
            }
            operation.cancelled = true;
            pending = null;
        }
        Future<?> task = operation.task;
        if (task != null) {
            task.cancel(true);
        }
    }

    private static boolean consumeResult(Chain chain) {
        if (!(chain.getThisObject() instanceof Activity activity)) {
            return false;
        }
        Pending operation;
        synchronized (LOCK) {
            operation = pending;
            if (operation == null || operation.owner.get() != activity) {
                return false;
            }
        }
        Result result = readResult(chain);
        if (result == null) {
            return false;
        }
        // Only the pending document request owned by this exact Activity belongs to NoP.
        synchronized (LOCK) {
            if (pending != operation || !operation.waitingForDocument) {
                return true;
            }
            operation.waitingForDocument = false;
        }
        try {
            if (result.code != Activity.RESULT_OK) {
                finish(operation, "已取消导出", null);
                return true;
            }
            Uri uri = result.data == null ? null : result.data.getData();
            if (uri == null) {
                throw new IOException("Missing output document");
            }
            Context application = activity.getApplicationContext();
            if (application == null) {
                throw new IllegalStateException("Application unavailable");
            }
            ContentResolver resolver = application.getContentResolver();
            Future<?> task = IO.submit(() -> write(operation, resolver, uri));
            operation.task = task;
            if (operation.cancelled) {
                task.cancel(true);
            }
        } catch (Throwable error) {
            finish(operation, "导出失败，请重试", error);
        }
        return true;
    }

    private static Result readResult(Chain chain) {
        Class<?>[] types = chain.getExecutable().getParameterTypes();
        for (int index = 0; index + 2 < types.length; index++) {
            if (types[index] == int.class && types[index + 1] == int.class
                    && Intent.class.isAssignableFrom(types[index + 2])
                    && chain.getArg(index) instanceof Integer
                    && ((Integer) chain.getArg(index)) == REQUEST_CODE
                    && chain.getArg(index + 1) instanceof Integer) {
                Object data = chain.getArg(index + 2);
                if (data == null || data instanceof Intent) {
                    return new Result((Integer) chain.getArg(index + 1), (Intent) data);
                }
            }
        }
        return null;
    }

    private static void write(Pending operation, ContentResolver resolver, Uri uri) {
        if (operation.cancelled) {
            return;
        }
        try (OutputStream stream = resolver.openOutputStream(uri, "w")) {
            if (stream == null) {
                throw new IOException("Unable to open output document");
            }
            byte[] bytes = operation.frozenReport.getBytes(StandardCharsets.UTF_8);
            for (int offset = 0; offset < bytes.length; offset += 8192) {
                if (operation.cancelled || Thread.currentThread().isInterrupted()) {
                    return;
                }
                stream.write(bytes, offset, Math.min(8192, bytes.length - offset));
            }
            if (operation.cancelled) {
                return;
            }
            stream.flush();
        } catch (Throwable error) {
            finish(operation, "导出失败，请重试", error);
            return;
        }
        finish(operation, "日志已保存", null);
    }

    private static void finish(Pending operation, String message, Throwable error) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> finish(operation, message, error));
            return;
        }
        synchronized (LOCK) {
            if (operation.cancelled || pending != operation) {
                return;
            }
            pending = null;
        }
        if (error != null) {
            recordFailure(error);
        }
        Activity activity = operation.owner.get();
        if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
            toast(activity, message);
        }
    }

    private static void toast(Activity activity, String message) {
        Context application = activity.getApplicationContext();
        if (application != null) {
            Toast.makeText(application, message, Toast.LENGTH_SHORT).show();
        }
    }

    private static void recordFailure(Throwable error) {
        try {
            DiagnosticLog.event("export", error.getClass().getSimpleName());
        } catch (Throwable ignored) {
            // A diagnostic sink must never disturb the host's result dispatcher.
        }
    }

    private static final class Pending {
        final WeakReference<Activity> owner;
        final String frozenReport;
        boolean waitingForDocument = true;
        volatile boolean cancelled;
        volatile Future<?> task;

        Pending(Activity activity, String frozenReport) {
            owner = new WeakReference<>(activity);
            this.frozenReport = frozenReport;
        }
    }

    private static final class Result {
        final int code;
        final Intent data;

        Result(int code, Intent data) {
            this.code = code;
            this.data = data;
        }
    }
}
