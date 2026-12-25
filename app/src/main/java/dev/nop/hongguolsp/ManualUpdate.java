package dev.nop.hongguolsp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;

/** Opens the module's dedicated update action only after a settings-row tap. */
final class ManualUpdate {
    private static final String PACKAGE = "dev.nop.hongguolsp";
    private static final String ACTION = PACKAGE + ".action.CHECK_UPDATE";

    private ManualUpdate() {
    }

    static void open(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        try {
            // Some systems filter MAIN using the caller's installed-app-list permission.
            // Use the exported update action, without querying packages or adding a launcher icon.
            Intent intent = new Intent(ACTION)
                    .setClassName(PACKAGE, PACKAGE + ".UpdateActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            // The host overrides Activity.startActivity and may swallow launch exceptions.
            Context application = activity.getApplicationContext();
            if (application == null) {
                throw new IllegalStateException("Application context unavailable");
            }
            application.startActivity(intent);
        } catch (RuntimeException error) {
            DiagnosticLog.event("manual-update", "launch failed " + error.getClass().getName());
            new AlertDialog.Builder(activity)
                    .setTitle("无法打开 NoP 更新")
                    .setMessage("系统阻止了更新页面的启动。请在 LSPosed 的 NoP 模块详情中打开更新页。")
                    .setPositiveButton("知道了", null)
                    .show();
        }
    }
}
