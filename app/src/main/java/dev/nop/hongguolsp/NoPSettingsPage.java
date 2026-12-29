package dev.nop.hongguolsp;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.lang.ref.WeakReference;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Full-window settings page displayed inside the target app, without module resources. */
final class NoPSettingsPage {
    private static WeakReference<Dialog> visibleDialog = new WeakReference<>(null);

    private final Activity activity;
    private final boolean dark;
    private final int background;
    private final int text;
    private final int muted;
    private final int accent;
    private final int selectable;
    private final LinearLayout content;

    private NoPSettingsPage(Activity activity) {
        this.activity = activity;
        dark = (activity.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        background = Color.parseColor(dark ? "#161616" : "#FFFFFF");
        text = Color.parseColor(dark ? "#EEEEEE" : "#1F1F1F");
        muted = Color.parseColor(dark ? "#AAAAAA" : "#707070");
        TypedValue value = new TypedValue();
        accent = activity.getTheme().resolveAttribute(android.R.attr.colorAccent, value, true)
                && value.type >= TypedValue.TYPE_FIRST_COLOR_INT
                && value.type <= TypedValue.TYPE_LAST_COLOR_INT
                ? value.data : Color.parseColor("#FF4D39");
        selectable = activity.getTheme().resolveAttribute(
                android.R.attr.selectableItemBackground, value, true) ? value.resourceId : 0;
        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 0, 0, dp(24));
    }

    static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            activity.runOnUiThread(() -> show(activity));
            return;
        }
        Dialog existing = visibleDialog.get();
        if (existing != null && existing.isShowing()) {
            return;
        }
        ModuleSettings.initialize(activity);
        new NoPSettingsPage(activity).open();
    }

    private void open() {
        Dialog dialog = new Dialog(activity, dark ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
        dialog.setOwnerActivity(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(false);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(background);
        root.setFitsSystemWindows(true);

        LinearLayout toolbar = new LinearLayout(activity);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(0, 0, dp(48), 0);
        TextView back = label("‹", 32, text, false);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("返回");
        back.setBackgroundResource(selectable);
        back.setOnClickListener(view -> dialog.dismiss());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = label(SidebarRows.TITLE, 17, text, true);
        title.setGravity(Gravity.CENTER);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        root.addView(toolbar, new LinearLayout.LayoutParams(MATCH_PARENT, dp(52)));

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.addView(content, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));

        section("播放体验");
        Switch backgroundSwitch = addOption("后台播放",
                "剧集切到后台后显示播放通知，继续播放和连播，首页预览除外。开启后不因提示音自动压低剧集音量，来电等中断仍照常处理。",
                ModuleSettings.isBackgroundPlaybackEnabled());
        backgroundSwitch.setOnCheckedChangeListener((button, checked) ->
                ModuleSettings.setBackgroundPlaybackEnabled(checked));
        Switch hideSwitch = addOption("隐藏播放控件",
                "播放 1 秒后隐藏控件，横屏时等比裁剪铺满画面。轻点暂停或退出时恢复，继续播放 1 秒后再次隐藏并铺满。",
                ModuleSettings.isHidePlayerControlsEnabled());
        hideSwitch.setOnCheckedChangeListener((button, checked) ->
                ModuleSettings.setHidePlayerControlsEnabled(checked));

        section("问题诊断");
        Switch logButtonSwitch = addOption("剧集内日志按钮",
                "在剧集页右侧显示“日志”按钮。关闭后仍可在这里导出最近 10 秒的日志。",
                ModuleSettings.isEpisodeLogButtonEnabled());
        logButtonSwitch.setOnCheckedChangeListener((button, checked) ->
                ModuleSettings.setEpisodeLogButtonEnabled(checked));
        addAction("导出最近 10 秒日志", null, view -> DiagnosticLog.export(activity));
        TextView note = label("日志只记录页面、播放器和广告视图状态，不含播放内容、账号和链接。",
                12, muted, false);
        note.setPadding(dp(16), 0, dp(16), dp(12));
        content.addView(note);

        section("版本更新");
        addAction("手动检查更新", "NoP " + BuildConfig.VERSION_NAME, view -> ManualUpdate.open(activity));

        ModuleSettings.ChangeListener listener = () -> {
            if (dialog.isShowing()) {
                backgroundSwitch.setChecked(ModuleSettings.isBackgroundPlaybackEnabled());
                hideSwitch.setChecked(ModuleSettings.isHidePlayerControlsEnabled());
                logButtonSwitch.setChecked(ModuleSettings.isEpisodeLogButtonEnabled());
            }
        };
        dialog.setOnDismissListener(ignored -> {
            ModuleSettings.removeChangeListener(listener);
            if (visibleDialog.get() == dialog) {
                visibleDialog.clear();
            }
        });
        dialog.setContentView(root);
        dialog.show();
        visibleDialog = new WeakReference<>(dialog);
        ModuleSettings.addChangeListener(listener);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setLayout(MATCH_PARENT, MATCH_PARENT);
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.setStatusBarColor(background);
            window.setNavigationBarColor(background);
            int visibility = dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            window.getDecorView().setSystemUiVisibility(visibility);
        }
    }

    static void onActivityDestroyed(Activity activity) {
        Dialog dialog = visibleDialog.get();
        if (dialog != null && dialog.getOwnerActivity() == activity) {
            dialog.dismiss();
            visibleDialog.clear();
        }
    }

    private void section(String name) {
        TextView heading = label(name, 12, muted, false);
        heading.setPadding(dp(16), dp(16), dp(16), dp(6));
        content.addView(heading);
    }

    // Match the sidebar's 56 dp rows, 16/12 dp insets and 14 sp labels.
    private LinearLayout row() {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(dp(16), 0, dp(12), 0);
        row.setBackgroundResource(selectable);
        content.addView(row, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        return row;
    }

    private Switch addOption(String title, String description, boolean checked) {
        LinearLayout row = row();
        LinearLayout copy = new LinearLayout(activity);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(0, dp(12), dp(12), dp(12));
        copy.addView(label(title, 14, text, true));
        TextView details = label(description, 12, muted, false);
        details.setLineSpacing(dp(2), 1);
        details.setPadding(0, dp(4), 0, 0);
        copy.addView(details);
        row.addView(copy, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));

        Switch toggle = new Switch(activity);
        toggle.setContentDescription(title);
        toggle.setChecked(checked);
        toggle.setShowText(false);
        toggle.setSplitTrack(false);
        int[][] states = {{android.R.attr.state_checked}, {}};
        toggle.setThumbTintList(new ColorStateList(states,
                new int[] {accent, Color.parseColor("#AAAAAA")}));
        toggle.setTrackTintList(new ColorStateList(states,
                new int[] {(accent & 0x00FFFFFF) | 0x55000000, Color.parseColor("#40888888")}));
        row.addView(toggle, new LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)));
        row.setOnClickListener(view -> toggle.setChecked(!toggle.isChecked()));
        return toggle;
    }

    private void addAction(String title, String detail, View.OnClickListener action) {
        LinearLayout row = row();
        row.addView(label(title, 14, text, true), new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        if (detail != null) {
            row.addView(label(detail, 13, muted, false),
                    new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        }
        TextView arrow = label("›", 22, muted, false);
        arrow.setGravity(Gravity.CENTER);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(arrow, new LinearLayout.LayoutParams(dp(20), WRAP_CONTENT));
        row.setOnClickListener(action);
    }

    private TextView label(String value, int size, int color, boolean medium) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return view;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
