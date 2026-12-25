package dev.nop.hongguolsp;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.system.ErrnoException;
import android.system.Os;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Standalone module UI. It deliberately has no Xposed or hooked-host dependencies. */
public final class UpdateActivity extends Activity {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "NoP-updater");
        thread.setDaemon(true);
        return thread;
    });
    private TextView status;
    private TextView notes;
    private TextView progressText;
    private ProgressBar progress;
    private Button checkButton;
    private Button downloadButton;
    private Button cancelButton;
    private long installedCode;
    private UpdateInfo availableUpdate;
    private UpdateInfo readyUpdate;
    private Operation operation;
    private boolean awaitingInstallPermission;
    private boolean destroyed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        setTheme(dark ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(savedInstanceState);
        String installedVersion = "未知";
        try {
            PackageInfo installed = getPackageManager().getPackageInfo(getPackageName(), 0);
            installedCode = ApkVerifier.versionCode(installed);
            installedVersion = installed.versionName + "（" + installedCode + "）";
        } catch (Exception error) {
            logFailure(error);
        }
        restoreDownloadedUpdate(savedInstanceState);
        buildUi(dark, installedVersion);
        if (readyUpdate != null) {
            availableUpdate = readyUpdate;
            notes.setText(readyUpdate.notes);
            status.setText("已有已下载的更新，安装前会重新验证。");
            updateButtons();
        } else {
            checkLatest();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (awaitingInstallPermission) {
            awaitingInstallPermission = false;
            if (!getPackageManager().canRequestPackageInstalls()) {
                status.setText("尚未允许 NoP 安装应用，可点“安装已下载更新”重试。");
                updateButtons();
            } else if (readyUpdate != null && operation == null) {
                // Returning from system settings never skips file/hash/signature verification.
                verifyAndInstall(readyUpdate);
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        if (readyUpdate != null) {
            state.putInt("ready_code", readyUpdate.versionCode);
            state.putString("ready_name", readyUpdate.versionName);
            state.putInt("ready_sdk", readyUpdate.minSdk);
            state.putString("ready_url", readyUpdate.apkUrl);
            state.putString("ready_sha256", readyUpdate.sha256);
            state.putLong("ready_size", readyUpdate.size);
            state.putString("ready_notes", readyUpdate.notes);
            state.putBoolean("awaiting_install_permission", awaitingInstallPermission);
        }
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        cancelOperation(false);
        super.onDestroy();
    }

    private void buildUi(boolean dark, String installedVersion) {
        int background = Color.parseColor(dark ? "#101724" : "#F5F7FB");
        int foreground = Color.parseColor(dark ? "#F3F7FC" : "#172239");
        int muted = Color.parseColor(dark ? "#A6B5CB" : "#63748A");
        int accent = Color.parseColor(dark ? "#51E6C1" : "#087C68");
        getWindow().setStatusBarColor(background);
        getWindow().setNavigationBarColor(background);
        int systemUi = dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        getWindow().getDecorView().setSystemUiVisibility(systemUi);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(background);
        scroll.setFillViewport(true);
        scroll.setFitsSystemWindows(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(20), dp(24), dp(32));
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));

        Button back = new Button(this);
        back.setText("返回");
        back.setOnClickListener(view -> finish());
        root.addView(back, new LinearLayout.LayoutParams(-2, -2));
        TextView heading = text("NoP 更新", 28, foreground);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        add(root, heading, 22);
        add(root, text("当前版本  " + installedVersion, 15, muted), 10);
        status = text("正在准备检查更新…", 17, foreground);
        add(root, status, 28);

        checkButton = new Button(this);
        checkButton.setText("检查 GitHub 最新版本");
        checkButton.setOnClickListener(view -> checkLatest());
        add(root, checkButton, 18);
        downloadButton = new Button(this);
        downloadButton.setText("下载并安装");
        downloadButton.setTextColor(dark ? Color.parseColor("#10251F") : Color.WHITE);
        downloadButton.setBackgroundTintList(ColorStateList.valueOf(accent));
        downloadButton.setOnClickListener(view -> {
            if (readyUpdate != null) {
                verifyAndInstall(readyUpdate);
            } else if (availableUpdate != null) {
                download(availableUpdate);
            }
        });
        add(root, downloadButton, 6);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressTintList(ColorStateList.valueOf(accent));
        progress.setVisibility(View.GONE);
        add(root, progress, 18);
        progressText = text("", 14, muted);
        progressText.setGravity(Gravity.CENTER_HORIZONTAL);
        progressText.setVisibility(View.GONE);
        add(root, progressText, 6);
        cancelButton = new Button(this);
        cancelButton.setText("取消操作");
        cancelButton.setVisibility(View.GONE);
        cancelButton.setOnClickListener(view -> cancelOperation(true));
        add(root, cancelButton, 6);

        TextView notesTitle = text("更新说明", 19, foreground);
        notesTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        add(root, notesTitle, 28);
        notes = text("暂未检查更新。", 16, muted);
        notes.setTextIsSelectable(true);
        notes.setLineSpacing(dp(4), 1);
        add(root, notes, 12);
        add(root, text("安装前会检查安装包完整性和签名，安装仍需您在系统界面确认。", 13, muted), 32);
        setContentView(scroll);
        updateButtons();
    }

    private TextView text(String value, int sp, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        return view;
    }

    private void add(LinearLayout root, View view, int marginTop) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.topMargin = dp(marginTop);
        root.addView(view, layout);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void updateButtons() {
        boolean busy = operation != null;
        checkButton.setEnabled(!busy);
        UpdateInfo candidate = readyUpdate == null ? availableUpdate : readyUpdate;
        boolean available = candidate != null && candidate.versionCode > installedCode
                && candidate.minSdk <= Build.VERSION.SDK_INT;
        downloadButton.setVisibility(available ? View.VISIBLE : View.GONE);
        downloadButton.setEnabled(!busy);
        downloadButton.setText(readyUpdate == null ? "下载并安装" : "安装已下载更新");
        cancelButton.setVisibility(busy ? View.VISIBLE : View.GONE);
    }

    private void checkLatest() {
        if (operation != null || destroyed) {
            return;
        }
        Operation current = begin(Stage.CHECK, null, "正在检查 GitHub 最新版本…");
        Future<?> task = IO.submit(() -> runCheck(current));
        current.setTask(task);
    }

    private static void runCheck(Operation operation) {
        try {
            checkCancelled(operation);
            UpdateInfo found = UpdateClient.fetch();
            checkCancelled(operation);
            post(operation, activity -> {
                activity.operation = null;
                activity.availableUpdate = found;
                if (activity.readyUpdate != null && (!activity.readyUpdate.sha256.equals(found.sha256)
                        || activity.readyUpdate.versionCode != found.versionCode)) {
                    activity.readyUpdate = null;
                }
                activity.notes.setText(found.notes.isEmpty() ? "本次更新暂无说明。" : found.notes);
                if (found.versionCode <= activity.installedCode) {
                    activity.status.setText("当前已是最新版本。");
                } else if (found.minSdk > Build.VERSION.SDK_INT) {
                    activity.status.setText("发现 " + found.versionName + "，但此版本需要 Android API "
                            + found.minSdk + " 或更高版本。");
                } else {
                    activity.status.setText("发现新版本 " + found.versionName + "（"
                            + found.versionCode + "）");
                }
                activity.idleUi();
            });
        } catch (Exception error) {
            failed(operation, error);
        }
    }

    private void download(UpdateInfo info) {
        if (operation != null || destroyed) {
            return;
        }
        readyUpdate = null;
        Operation current = begin(Stage.DOWNLOAD, info, "正在下载更新…");
        Future<?> task = IO.submit(() -> runDownload(current));
        current.setTask(task);
    }

    private static void runDownload(Operation operation) {
        HttpURLConnection connection = null;
        try {
            checkCancelled(operation);
            UpdateInfo info = validated(operation.info);
            File directory = ApkProvider.updatesDirectory(operation.application);
            if (!directory.isDirectory() && !directory.mkdirs()) {
                throw new IOException("Update directory unavailable");
            }
            File partial = ApkProvider.partialFile(operation.application);
            operation.partial = partial;
            if (partial.exists() && !partial.delete()) {
                throw new IOException("Stale partial package unavailable");
            }
            checkCancelled(operation);
            connection = UpdateClient.open(new URL(info.apkUrl));
            operation.connection = connection;
            checkCancelled(operation);
            String length = connection.getHeaderField("Content-Length");
            if (length != null) {
                try {
                    if (Long.parseLong(length) != info.size) {
                        throw new IOException("Update response size differs from release metadata");
                    }
                } catch (NumberFormatException error) {
                    throw new IOException("Invalid update response length", error);
                }
            }
            MessageDigest digest = sha256();
            long total = 0;
            long lastProgress = 0;
            try (InputStream input = connection.getInputStream();
                    FileOutputStream output = new FileOutputStream(partial)) {
                byte[] buffer = new byte[32 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    checkCancelled(operation);
                    if (count > info.size - total || total + count > UpdatePolicy.MAX_APK_SIZE) {
                        throw new IOException("Update package exceeds expected size");
                    }
                    output.write(buffer, 0, count);
                    digest.update(buffer, 0, count);
                    total += count;
                    long now = SystemClock.uptimeMillis();
                    if (now - lastProgress >= 150 || total == info.size) {
                        long downloaded = total;
                        post(operation, activity -> activity.showProgress(downloaded, info.size));
                        lastProgress = now;
                    }
                }
                output.flush();
                output.getFD().sync();
            }
            checkDigest(digest.digest(), total, info);
            checkCancelled(operation);
            ApkVerifier.verify(operation.application, partial, info);
            checkCancelled(operation);
            File ready = ApkProvider.updateFile(operation.application);
            try {
                // Atomic same-directory replacement keeps any already-open old installer FD intact.
                Os.rename(partial.getAbsolutePath(), ready.getAbsolutePath());
            } catch (ErrnoException error) {
                throw new IOException("Unable to publish verified update", error);
            }
            operation.partial = null;
            post(operation, activity -> {
                activity.operation = null;
                activity.readyUpdate = info;
                activity.idleUi();
                activity.verifyAndInstall(info);
            });
        } catch (Exception error) {
            failed(operation, error);
        } finally {
            operation.connection = null;
            if (connection != null) {
                connection.disconnect();
            }
            deletePartial(operation);
        }
    }

    private void verifyAndInstall(UpdateInfo info) {
        if (operation != null || destroyed) {
            return;
        }
        Operation current = begin(Stage.VERIFY, info, "正在验证已下载的安装包…");
        Future<?> task = IO.submit(() -> runVerification(current));
        current.setTask(task);
    }

    private static void runVerification(Operation operation) {
        try {
            UpdateInfo info = validated(operation.info);
            File ready = ApkProvider.updateFile(operation.application);
            MessageDigest digest = sha256();
            long total = 0;
            try (InputStream input = new FileInputStream(ready)) {
                byte[] buffer = new byte[32 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    checkCancelled(operation);
                    if (count > info.size - total || total + count > UpdatePolicy.MAX_APK_SIZE) {
                        throw new IOException("Saved update size differs from release metadata");
                    }
                    digest.update(buffer, 0, count);
                    total += count;
                }
            }
            checkDigest(digest.digest(), total, info);
            ApkVerifier.verify(operation.application, ready, info);
            checkCancelled(operation);
            post(operation, activity -> {
                activity.operation = null;
                activity.readyUpdate = info;
                activity.idleUi();
                activity.openInstaller(info);
            });
        } catch (Exception error) {
            failed(operation, error);
        }
    }

    private void openInstaller(UpdateInfo info) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            readyUpdate = info;
            awaitingInstallPermission = true;
            status.setText("请允许 NoP 安装应用，返回后会再次验证安装包。");
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception error) {
                awaitingInstallPermission = false;
                logFailure(error);
                status.setText("无法打开安装授权页面，请在系统设置中允许 NoP 安装应用后重试。");
            }
            updateButtons();
            return;
        }
        try {
            Intent install = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(ApkProvider.UPDATE_URI, ApkProvider.MIME_TYPE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            install.setClipData(ClipData.newRawUri("NoP update", ApkProvider.UPDATE_URI));
            startActivity(install);
            status.setText("安装包已验证，请在系统界面确认安装。");
        } catch (Exception error) {
            logFailure(error);
            status.setText("无法打开系统安装器，可点“安装已下载更新”重试。");
        }
        updateButtons();
    }

    private Operation begin(Stage stage, UpdateInfo info, String message) {
        Operation next = new Operation(this, stage, info);
        operation = next;
        status.setText(message);
        progress.setIndeterminate(stage != Stage.DOWNLOAD);
        progress.setProgress(0);
        progress.setVisibility(View.VISIBLE);
        progressText.setText(stage == Stage.DOWNLOAD ? "0%" : "");
        progressText.setVisibility(stage == Stage.DOWNLOAD ? View.VISIBLE : View.GONE);
        updateButtons();
        return next;
    }

    private void idleUi() {
        progress.setVisibility(View.GONE);
        progressText.setVisibility(View.GONE);
        updateButtons();
    }

    private void showProgress(long downloaded, long size) {
        int percent = (int) (downloaded * 100 / size);
        progress.setProgress(percent);
        progressText.setText(percent + "% · " + (downloaded / 1024) + " / " + (size / 1024) + " KB");
    }

    private void cancelOperation(boolean showMessage) {
        Operation current = operation;
        operation = null;
        if (current != null) {
            current.cancelled = true;
            HttpURLConnection connection = current.connection;
            if (connection != null) {
                connection.disconnect();
            }
            Future<?> task = current.task;
            if (task != null) {
                task.cancel(true);
            }
        }
        if (showMessage && !destroyed) {
            status.setText("操作已取消，可以重新尝试。");
            idleUi();
        }
    }

    private static void failed(Operation operation, Exception error) {
        if (operation.cancelled || error instanceof CancellationException
                || Thread.currentThread().isInterrupted()) {
            return;
        }
        logFailure(error);
        post(operation, activity -> {
            activity.operation = null;
            if (operation.stage == Stage.VERIFY) {
                activity.readyUpdate = null;
            }
            activity.status.setText("操作失败（" + error.getClass().getSimpleName() + "），请重试。");
            activity.idleUi();
        });
    }

    private static void post(Operation operation, UiAction action) {
        MAIN.post(() -> {
            UpdateActivity activity = operation.owner.get();
            if (!operation.cancelled && activity != null && !activity.destroyed
                    && !activity.isFinishing() && activity.operation == operation) {
                action.run(activity);
            }
        });
    }

    private void restoreDownloadedUpdate(Bundle saved) {
        if (saved == null || !saved.containsKey("ready_code")) {
            return;
        }
        try {
            readyUpdate = UpdatePolicy.validate(1, saved.getInt("ready_code"),
                    saved.getString("ready_name"), saved.getInt("ready_sdk"),
                    saved.getString("ready_url"), saved.getString("ready_sha256"),
                    saved.getLong("ready_size"), saved.getString("ready_notes"));
            awaitingInstallPermission = saved.getBoolean("awaiting_install_permission", false);
        } catch (IOException error) {
            logFailure(error);
        }
    }

    private static UpdateInfo validated(UpdateInfo info) throws IOException {
        if (info == null) {
            throw new IOException("Update metadata unavailable");
        }
        return UpdatePolicy.validate(1, info.versionCode, info.versionName, info.minSdk,
                info.apkUrl, info.sha256, info.size, info.notes);
    }

    private static MessageDigest sha256() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IOException("SHA-256 unavailable", error);
        }
    }

    private static void checkDigest(byte[] actual, long size, UpdateInfo info) throws IOException {
        if (size != info.size || size <= 0 || size > UpdatePolicy.MAX_APK_SIZE) {
            throw new IOException("Update package size differs from release metadata");
        }
        byte[] expected = new byte[32];
        for (int index = 0; index < expected.length; index++) {
            int high = Character.digit(info.sha256.charAt(index * 2), 16);
            int low = Character.digit(info.sha256.charAt(index * 2 + 1), 16);
            if (high < 0 || low < 0) {
                throw new IOException("Invalid update checksum metadata");
            }
            expected[index] = (byte) ((high << 4) | low);
        }
        if (!MessageDigest.isEqual(actual, expected)) {
            throw new IOException("Update package checksum differs from release metadata");
        }
    }

    private static void checkCancelled(Operation operation) {
        if (operation.cancelled || Thread.currentThread().isInterrupted()) {
            throw new CancellationException();
        }
    }

    private static void deletePartial(Operation operation) {
        File partial = operation.partial;
        operation.partial = null;
        if (partial != null && partial.exists() && !partial.delete()) {
            logFailure(new IOException("Unable to remove partial update"));
        }
    }

    private static void logFailure(Throwable error) {
        // Never put response URLs, redirect query strings or exception messages in logs.
        Log.w("NoPUpdater", error.getClass().getSimpleName());
    }

    private enum Stage { CHECK, DOWNLOAD, VERIFY }

    private interface UiAction {
        void run(UpdateActivity activity);
    }

    private static final class Operation {
        final WeakReference<UpdateActivity> owner;
        final Context application;
        final Stage stage;
        final UpdateInfo info;
        volatile boolean cancelled;
        volatile Future<?> task;
        volatile HttpURLConnection connection;
        volatile File partial;

        Operation(UpdateActivity activity, Stage stage, UpdateInfo info) {
            owner = new WeakReference<>(activity);
            application = activity.getApplicationContext();
            this.stage = stage;
            this.info = info;
        }

        void setTask(Future<?> task) {
            this.task = task;
            if (cancelled) {
                task.cancel(true);
            }
        }
    }
}
