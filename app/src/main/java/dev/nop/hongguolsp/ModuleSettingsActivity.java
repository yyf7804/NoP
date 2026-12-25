package dev.nop.hongguolsp;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Module settings for the Hongguo short-drama integration. */
public final class ModuleSettingsActivity extends Activity {
    private int background;
    private int text;
    private int muted;
    private int rowBackground;
    private int selectable;

    @Override
    protected void onCreate(Bundle state) {
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        setTheme(dark ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(state);
        background = Color.parseColor(dark ? "#101011" : "#F6F7F8");
        rowBackground = Color.parseColor(dark ? "#1E2022" : "#FFFFFF");
        text = Color.parseColor(dark ? "#E7E9EB" : "#18191C");
        muted = Color.parseColor(dark ? "#8B9097" : "#9499A0");
        TypedValue selectableValue = new TypedValue();
        selectable = getTheme().resolveAttribute(android.R.attr.selectableItemBackground,
                selectableValue, true) ? selectableValue.resourceId : 0;
        getWindow().setStatusBarColor(rowBackground);
        getWindow().setNavigationBarColor(background);
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0
                : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        showPage();
    }

    private void showPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(background);
        page.setFitsSystemWindows(true);
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setBackgroundColor(rowBackground);
        toolbar.setPadding(0, 0, dp(48), 0);
        TextView back = label("‹", 32, text, 0);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("返回");
        back.setBackgroundResource(selectable);
        back.setOnClickListener(v -> finish());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView heading = label("NoP 设置", 17, text, 0);
        heading.setGravity(Gravity.CENTER);
        toolbar.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(toolbar, new LinearLayout.LayoutParams(-1, dp(52)));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, 0, 0, dp(28));
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        root.addView(label("红果短剧", 14, muted, 26));
        root.addView(label("请在红果“我的”右上角菜单中，打开“设置”下方的“NoP 设置”。"
                + "后台播放、隐藏控件与日志设置保存在红果内。", 14, muted, 8));
        root.addView(label("版本更新", 14, muted, 30));
        addButton(root, "手动检查更新 · NoP " + BuildConfig.VERSION_NAME,
                v -> ManualUpdate.open(this));
        setContentView(page);
    }

    private void addButton(LinearLayout root, String title, View.OnClickListener click) {
        LinearLayout row = row(root);
        TextView name = label(title, 14, text, 0);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextView arrow = label("›", 22, muted, 0);
        arrow.setGravity(Gravity.CENTER);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(arrow, new LinearLayout.LayoutParams(dp(20), -2));
        row.setOnClickListener(click);
    }

    private LinearLayout row(LinearLayout root) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(12), 0);
        row.setMinimumHeight(dp(56));
        row.setBackgroundColor(rowBackground);
        if (selectable != 0) row.setForeground(getDrawable(selectable));
        root.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private TextView label(String value, int size, int color, int top) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setPadding(dp(16), dp(top), dp(16), dp(8));
        view.setLineSpacing(dp(3), 1);
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
