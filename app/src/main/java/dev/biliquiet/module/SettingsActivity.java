package dev.biliquiet.module;

import static dev.biliquiet.module.Appearance.*;
import static dev.biliquiet.module.Appearance.Symbol.*;
import static dev.biliquiet.module.Rules.*;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.format.Formatter;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class SettingsActivity extends Activity
        implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static final int HOME = 0, THEME = 1, DETAILS = 2, UPDATES = 3;
    private static final int INSTALL_PERMISSION = 41;
    private static final String PAGE = "page";
    private static final String[] MODES = {"跟随系统", "浅色", "深色"};
    private static final Symbol[] MODE_ICONS = {AUTO, SUN, MOON};
    private final NumberFormat number = NumberFormat.getIntegerInstance(Locale.CHINA);
    private final TextView[] counts = new TextView[ADS], matched = new TextView[ADS + 1];
    private final Appearance.Toggle[] toggles = new Appearance.Toggle[ADS + 1];
    private QuietApp app;
    private SharedPreferences prefs;
    private Appearance ui;
    private int page;
    private LinearLayout body;
    private ScrollView scroll;
    private TextView total, last, connection, summary, all, scan, build;
    private TextView updateNotice, updateTitle, updateStatus, updateButton, recheck, notes;
    private ProgressBar downloadProgress;
    private boolean updating;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        app = (QuietApp) getApplication();
        prefs = app.local;
        page = getIntent().getIntExtra(PAGE, HOME);
        if (page != THEME && page != DETAILS && page != UPDATES) page = HOME;
        render(0);
    }

    private void render(int offset) {
        ui = new Appearance(this, prefs);
        getWindow()
                .getDecorView()
                .setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                                | (ui.dark
                                        ? 0
                                        : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                                                | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR));
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(ui.bg));
        if (Build.VERSION.SDK_INT >= 29) getWindow().setNavigationBarContrastEnforced(false);
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.bg);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOnApplyWindowInsetsListener(
                (v, in) -> {
                    v.setPadding(
                            in.getSystemWindowInsetLeft(),
                            in.getSystemWindowInsetTop(),
                            in.getSystemWindowInsetRight(),
                            in.getSystemWindowInsetBottom());
                    return in;
                });
        body = ui.col();
        ui.pad(body, 16, 10, 16, 32);
        FrameLayout.LayoutParams lp =
                new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL);
        if (getResources().getConfiguration().screenWidthDp > 600) lp.width = ui.dp(600);
        scroll.addView(body, lp);
        if (page == HOME) home();
        else if (page == DETAILS) details();
        else if (page == UPDATES) updates();
        else appearance();
        setContentView(scroll);
        scroll.requestApplyInsets();
        if (offset > 0) scroll.post(() -> scroll.scrollTo(0, offset));
        refresh();
    }

    private void navigate(int next) {
        startActivity(new Intent(this, SettingsActivity.class).putExtra(PAGE, next));
    }

    private View action(Symbol symbol, String description, View.OnClickListener listener) {
        View button = ui.icon(symbol, ui.title);
        button.setContentDescription(description);
        ui.click(button, 24, listener);
        return button;
    }

    private LinearLayout bar(String title) {
        LinearLayout row = ui.row();
        if (page != HOME) row.addView(action(BACK, "返回", v -> finish()), ui.dp(42), ui.dp(48));
        TextView name = ui.text(title, page == HOME ? 29 : 23, ui.title, true);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        ui.pad(name, 5, 0, 0, 0);
        row.addView(name, ui.flex());
        ui.pad(row, 0, 4, 0, 14);
        body.addView(row);
        return row;
    }

    private void section(String name) {
        TextView title = ui.text(name, 14, ui.sub, true);
        ui.pad(title, 9, 20, 8, 9);
        body.addView(title);
    }

    private TextView note(String label) {
        TextView t = ui.text(label, 13, ui.sub, false);
        t.setLineSpacing(ui.dp(2), 1);
        ui.pad(t, 9, 10, 9, 0);
        body.addView(t);
        return t;
    }

    private LinearLayout line(LinearLayout group, String text, String hint) {
        if (group.getChildCount() > 0) ui.divider(group);
        LinearLayout row = ui.row();
        ui.pad(row, 17, 1, 14, 1);
        row.setMinimumHeight(ui.dp(55));
        LinearLayout labels = ui.col();
        ui.pad(labels, 0, 10, 6, 10);
        labels.addView(ui.text(text, 16, ui.title, false));
        if (hint != null) {
            TextView extra = ui.text(hint, 12.5f, ui.sub, false);
            ui.pad(extra, 0, 4, 0, 0);
            labels.addView(extra);
        }
        row.addView(labels, ui.flex());
        group.addView(row);
        return row;
    }

    private Appearance.Toggle toggle(
            LinearLayout row,
            String label,
            boolean active,
            CompoundButton.OnCheckedChangeListener callback) {
        Appearance.Toggle button = ui.new Toggle(label, active, callback);
        row.addView(button, ui.dp(48), ui.dp(48));
        ui.click(row, 12, v -> button.performClick());
        return button;
    }

    private void rule(LinearLayout box, int i) {
        String caption = i == STORY ? "保留原始画幅，可查看简介和评论" : null;
        if (i == MENTIONS) caption = "隐藏游戏卡片和商业推广";
        if (i == TRAFFIC) caption = "隐藏「立即免流」等推广，保留流量提醒";
        LinearLayout row = line(box, NAMES[i], caption);
        if (i != STORY) {
            TextView n = ui.text("", 14, ui.sub, false);
            n.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            n.setFontFeatureSettings("tnum");
            ui.pad(n, 0, 1, 12, 0);
            row.addView(n);
            counts[i] = n;
        }
        toggles[i] =
                toggle(
                        row,
                        NAMES[i],
                        enabled(prefs.getInt(MASK, ALL), i),
                        (button, on) -> {
                            if (updating) return;
                            int flags = prefs.getInt(MASK, ALL);
                            app.setMask(on ? flags | (1 << i) : flags & ~(1 << i));
                        });
    }

    private void home() {
        LinearLayout top = bar("留白");
        top.addView(action(UPDATE, "版本更新", v -> navigate(UPDATES)), ui.dp(44), ui.dp(48));
        top.addView(action(PALETTE, "外观", v -> navigate(THEME)), ui.dp(48), ui.dp(48));
        LinearLayout open = ui.row();
        open.setBackground(ui.round(ui.card, 24));
        open.setMinimumHeight(ui.dp(42));
        ui.pad(open, 14, 4, 9, 4);
        open.addView(ui.text("打开哔哩哔哩", 13, ui.title, true));
        View arrow = ui.icon(OPEN, ui.title);
        LinearLayout.LayoutParams arrowSize = new LinearLayout.LayoutParams(ui.dp(23), ui.dp(24));
        arrowSize.setMarginStart(ui.dp(3));
        open.addView(arrow, arrowSize);
        ui.click(open, 24, v -> openHost());
        top.addView(open);

        updateNotice = ui.text("", 14, ui.accent, true);
        updateNotice.setBackground(ui.round(ui.tint, 16));
        ui.pad(updateNotice, 17, 14, 17, 14);
        ui.click(updateNotice, 16, v -> navigate(UPDATES));
        LinearLayout.LayoutParams noticeSize = new LinearLayout.LayoutParams(-1, -2);
        noticeSize.bottomMargin = ui.dp(12);
        body.addView(updateNotice, noticeSize);
        refreshUpdates();

        LinearLayout overview = ui.box();
        FrameLayout header = new FrameLayout(this);
        header.setBackground(
                new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[] {
                            blend(ui.brand, 0xff081929, .27f),
                            ui.brand,
                            blend(ui.brand, ui.accent, .22f)
                        }));
        header.addView(ui.headerArt(), -1, -1);
        LinearLayout info = ui.col();
        ui.pad(info, 20, 17, 16, 17);
        info.addView(ui.text("累计拦截", 14, 0xedffffff, true));
        total = ui.text("0", 40, Color.WHITE, true);
        total.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        total.setLetterSpacing(-.025f);
        total.setSingleLine();
        total.setAutoSizeTextTypeUniformWithConfiguration(18, 40, 1, TypedValue.COMPLEX_UNIT_SP);
        ui.pad(total, 0, 0, 0, 0);
        LinearLayout.LayoutParams value = new LinearLayout.LayoutParams(-1, ui.dp(55));
        value.setMarginEnd(ui.dp(85));
        info.addView(total, value);
        last = ui.text("", 12, 0xe0ffffff, false);
        ui.pad(last, 0, 2, 0, 0);
        info.addView(last);
        header.addView(info, -1, -2);
        overview.addView(header);
        LinearLayout status = ui.row();
        status.setMinimumHeight(ui.dp(53));
        ui.pad(status, 17, 10, 10, 10);
        status.addView(ui.text("适配状态", 15, ui.title, true));
        summary = ui.text("", 13, ui.sub, false);
        summary.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        ui.pad(summary, 5, 0, 1, 0);
        status.addView(summary, ui.flex());
        status.addView(ui.icon(NEXT, ui.faint), ui.dp(24), ui.dp(24));
        ui.click(status, 12, v -> navigate(DETAILS));
        overview.addView(status);
        body.addView(overview);

        section("播放方式");
        LinearLayout play = ui.box();
        rule(play, STORY);
        body.addView(play);
        LinearLayout section = ui.row();
        ui.pad(section, 9, 6, 0, 0);
        section.addView(ui.text("广告过滤", 14, ui.sub, true), ui.flex());
        all = ui.text("", 13, ui.accent, true);
        all.setMinHeight(ui.dp(46));
        ui.pad(all, 12, 0, 10, 0);
        ui.click(
                all,
                16,
                v -> {
                    int flags = prefs.getInt(MASK, ALL), ads = (1 << ADS) - 1;
                    app.setMask((flags & ads) == ads ? flags & ~ads : flags | ads);
                });
        section.addView(all);
        body.addView(section);
        LinearLayout list = ui.box();
        for (int i = 0; i < ADS; i++) rule(list, i);
        body.addView(list);
        note("数字按过滤掉的广告计数。修改后刷新列表或重新打开视频即可。");
        TextView version = note("留白 " + BuildConfig.VERSION_NAME + "   ·   检查更新");
        version.setGravity(Gravity.CENTER);
        version.setMinHeight(ui.dp(48));
        ui.click(version, 16, v -> navigate(UPDATES));
    }

    private void updates() {
        bar("版本更新");
        AppUpdates updates = app.updates();
        LinearLayout box = ui.box();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        ui.pad(box, 20, 24, 20, 16);
        updateTitle = ui.text("", 22, ui.title, true);
        updateTitle.setGravity(Gravity.CENTER);
        box.addView(updateTitle);
        updateStatus = ui.text("", 14, ui.sub, false);
        updateStatus.setGravity(Gravity.CENTER);
        ui.pad(updateStatus, 0, 8, 0, 18);
        box.addView(updateStatus);
        downloadProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        downloadProgress.setMax(100);
        downloadProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(ui.accent));
        box.addView(downloadProgress, -1, ui.dp(20));
        updateButton = ui.text("", 16, ui.dark ? Color.BLACK : Color.WHITE, true);
        updateButton.setBackground(ui.round(ui.accent, 24));
        updateButton.setGravity(Gravity.CENTER);
        ui.click(updateButton, 24, v -> updateAction());
        box.addView(updateButton, -1, ui.dp(48));
        recheck = ui.text("重新检查", 14, ui.accent, true);
        recheck.setGravity(Gravity.CENTER);
        ui.click(recheck, 18, v -> updates.check(true));
        box.addView(recheck, -1, ui.dp(44));
        body.addView(box);
        notes = note("");
        notes.setTextColor(ui.title);
        notes.setTextSize(14);
        notes.setLineSpacing(ui.dp(4), 1);
        section("更新设置");
        LinearLayout options = ui.box();
        toggle(
                line(options, "自动检查更新", "打开留白时检查，每天一次"),
                "自动检查更新",
                updates.automatic(),
                (button, active) -> updates.automatic(active));
        LinearLayout link = line(options, "查看发布记录", "GitHub Releases");
        link.addView(ui.icon(OPEN, ui.accent), ui.dp(24), ui.dp(24));
        ui.click(
                link,
                16,
                v -> {
                    try {
                        startActivity(
                                new Intent(Intent.ACTION_VIEW, Uri.parse(UpdateRelease.PAGE)));
                    } catch (RuntimeException e) {
                        Toast.makeText(this, "无法打开浏览器", Toast.LENGTH_SHORT).show();
                    }
                });
        body.addView(options);
        note("只检查正式版。下载前会显示文件大小，安装前会校验文件和签名。更新后请强行停止哔哩哔哩再重新打开。");
        refreshUpdates();
    }

    private void refreshUpdates() {
        AppUpdates updates = app.updates();
        UpdateRelease release = updates.release;
        if (page == HOME) {
            updateNotice.setVisibility(release == null ? View.GONE : View.VISIBLE);
            if (release != null)
                updateNotice.setText(
                        "留白 " + release.version + (updates.ready() ? " 已下载，点此安装" : " 可用，查看更新"));
            return;
        }
        if (page != UPDATES) return;
        boolean fetching = updates.task == AppUpdates.Task.DOWNLOAD;
        boolean ready = updates.ready();
        updateTitle.setText(
                release == null ? "留白 " + BuildConfig.VERSION_NAME : "发现新版 " + release.version);
        String status = updates.message;
        if (fetching) status = "正在下载  " + updates.progress + "%";
        if (status.isEmpty()) {
            if (ready) status = "校验通过，可以安装";
            else if (release != null) status = "当前版本 " + BuildConfig.VERSION_NAME;
            else if (updates.checked() == 0) status = "尚未检查更新";
            else
                status =
                        "上次检查  "
                                + new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
                                        .format(new Date(updates.checked()));
        }
        updateStatus.setText(status);
        downloadProgress.setVisibility(fetching ? View.VISIBLE : View.GONE);
        downloadProgress.setProgress(updates.progress);
        updateButton.setEnabled(!updates.busy());
        updateButton.setAlpha(updates.busy() ? .6f : 1f);
        if (updates.task == AppUpdates.Task.CHECK) updateButton.setText("正在检查…");
        else if (fetching) updateButton.setText("下载中…");
        else if (updates.task == AppUpdates.Task.INSTALL) updateButton.setText("正在准备安装…");
        else if (updates.hasConfirmation()) updateButton.setText("继续安装");
        else if (release == null) updateButton.setText("检查更新");
        else if (ready) updateButton.setText("安装更新");
        else updateButton.setText("下载更新  ·  " + Formatter.formatShortFileSize(this, release.size));
        recheck.setVisibility(
                release != null && !updates.busy() && !updates.hasConfirmation()
                        ? View.VISIBLE
                        : View.GONE);
        notes.setVisibility(release != null && !release.notes.isEmpty() ? View.VISIBLE : View.GONE);
        if (release != null && !fetching)
            notes.setText(
                    release.notes.replace("**", "").replace("### ", "").replace("`", "").trim());
    }

    private void updateAction() {
        AppUpdates updates = app.updates();
        if (updates.busy()) return;
        if (updates.hasConfirmation()) updates.install();
        else if (updates.release == null) updates.check(true);
        else if (!updates.ready()) updates.download();
        else if (getPackageManager().canRequestPackageInstalls()) updates.install();
        else {
            try {
                startActivityForResult(
                        new Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + getPackageName())),
                        INSTALL_PERMISSION);
            } catch (RuntimeException e) {
                Toast.makeText(this, "请在系统设置中允许留白安装应用", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != INSTALL_PERMISSION || page != UPDATES) return;
        if (getPackageManager().canRequestPackageInstalls()) app.updates().install();
        else Toast.makeText(this, "未授权安装，已保留下载的安装包", Toast.LENGTH_SHORT).show();
    }

    private void details() {
        LinearLayout title = bar("适配状态");
        title.addView(action(CLEAR, "清零统计", v -> confirmReset()), ui.dp(48), ui.dp(48));
        LinearLayout status = ui.box();
        ui.pad(status, 18, 17, 18, 17);
        connection = ui.text("", 17, ui.title, true);
        status.addView(connection);
        build = ui.text("", 13, ui.sub, false);
        build.setLineSpacing(ui.dp(4), 1);
        ui.pad(build, 0, 9, 0, 0);
        status.addView(build);
        body.addView(status);
        section("自动适配");
        LinearLayout controls = ui.box();
        scan = ui.text("", 14, ui.sub, false);
        ui.pad(scan, 17, 15, 17, 15);
        controls.addView(scan);
        LinearLayout request = line(controls, "重新扫描", null);
        request.addView(ui.icon(RELOAD, ui.accent), ui.dp(24), ui.dp(24));
        ui.click(
                request,
                14,
                v -> {
                    app.rescan();
                    refresh();
                    Toast.makeText(this, "同步设置后，强行停止并重新打开哔哩哔哩", Toast.LENGTH_LONG).show();
                });
        body.addView(controls);
        section("方法匹配结果");
        LinearLayout results = ui.box();
        for (int i = 0; i <= ADS; i++) {
            LinearLayout row = line(results, NAMES[i], null);
            matched[i] = ui.text("", 13, ui.sub, false);
            row.addView(matched[i]);
        }
        body.addView(results);
        note("已匹配表示找到了对应方法。哔哩哔哩调整页面或广告样式后，部分位置仍可能出现广告。");
    }

    private void appearance() {
        bar("外观");
        LinearLayout modes = ui.box();
        modes.setOrientation(LinearLayout.HORIZONTAL);
        ui.pad(modes, 5, 5, 5, 5);
        for (int i = 0; i < MODES.length; i++) {
            final int choice = i;
            LinearLayout item = ui.col();
            item.setGravity(Gravity.CENTER);
            boolean active = i == ui.mode;
            int color = active ? ui.accent : ui.sub;
            if (active) item.setBackground(ui.round(ui.tint, 16));
            item.setSelected(active);
            ui.pad(item, 0, 9, 0, 12);
            item.addView(ui.icon(MODE_ICONS[i], color), ui.dp(32), ui.dp(32));
            TextView mode = ui.text(MODES[i], 14, color, active);
            mode.setGravity(Gravity.CENTER);
            item.addView(mode);
            ui.click(item, 16, v -> setThemeValue(NIGHT, choice));
            modes.addView(item, ui.flex());
        }
        body.addView(modes);
        section("深色模式");
        LinearLayout options = ui.box();
        toggle(line(options, "纯黑背景", "在深色模式下使用"), "纯黑背景", ui.pure, (v, b) -> setThemeFlag(PURE, b));
        body.addView(options);
        section("主题色");
        LinearLayout colors = ui.box();
        if (Build.VERSION.SDK_INT >= 31) {
            toggle(
                    line(colors, "使用系统配色", "跟随系统的动态颜色"),
                    "使用系统配色",
                    ui.dynamic,
                    (v, b) -> setThemeFlag(Appearance.DYNAMIC, b));
        }
        if (!ui.dynamic) {
            if (colors.getChildCount() > 0) ui.divider(colors);
            for (int i = 0; i < 2; i++) {
                LinearLayout strip = ui.row();
                ui.pad(strip, 6, i == 0 ? 9 : 0, 6, i == 1 ? 9 : 0);
                for (int j = 0; j < 3; j++) {
                    int choice = i * 3 + j;
                    boolean selected = choice == ui.palette;
                    LinearLayout item = ui.col();
                    item.setGravity(Gravity.CENTER);
                    ui.pad(item, 4, 11, 4, 11);
                    int tone = (ui.dark ? DARK : LIGHT)[choice];
                    View dot =
                            selected
                                    ? ui.icon(TICK, ui.dark ? Color.BLACK : Color.WHITE)
                                    : new View(this);
                    dot.setBackground(ui.round(tone, 30));
                    item.addView(dot, ui.dp(36), ui.dp(36));
                    TextView label =
                            ui.text(LABELS[choice], 13, selected ? ui.accent : ui.sub, selected);
                    label.setGravity(Gravity.CENTER);
                    ui.pad(label, 0, 7, 0, 0);
                    item.addView(label);
                    item.setSelected(selected);
                    ui.click(item, 16, v -> setThemeValue(COLOR, choice));
                    strip.addView(item, ui.flex());
                }
                colors.addView(strip);
            }
        }
        body.addView(colors);
        note("外观只影响留白的设置页。");
    }

    private void setThemeValue(String key, int value) {
        prefs.edit().putInt(key, value).apply();
        render(scroll.getScrollY());
    }

    private void setThemeFlag(String key, boolean value) {
        prefs.edit().putBoolean(key, value).apply();
        render(scroll.getScrollY());
    }

    private void confirmReset() {
        new AlertDialog.Builder(
                        this,
                        ui.dark
                                ? android.R.style.Theme_Material_Dialog_Alert
                                : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("清零统计？")
                .setMessage("清空各类广告的拦截次数，保留开关和适配缓存。")
                .setNegativeButton("取消", null)
                .setPositiveButton(
                        "清零",
                        (d, w) -> {
                            CounterProvider.reset(prefs);
                            refresh();
                        })
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (page == HOME) {
            Appearance next = new Appearance(this, prefs);
            if (next.accent != ui.accent || next.bg != ui.bg || next.dark != ui.dark)
                render(scroll.getScrollY());
        }
        app.listener = this::refresh;
        if (page == HOME || page == UPDATES) {
            AppUpdates updates = app.updates();
            updates.listener = this::refreshUpdates;
            refreshUpdates();
            updates.check(false);
        }
        prefs.registerOnSharedPreferenceChangeListener(this);
        app.publish();
        refresh();
    }

    @Override
    protected void onPause() {
        if (page == HOME || page == UPDATES) app.updates().listener = null;
        prefs.unregisterOnSharedPreferenceChangeListener(this);
        app.listener = null;
        super.onPause();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
        if ("seen".equals(key)
                || MASK.equals(key)
                || "scanState".equals(key)
                || "total0".equals(key)) refresh();
    }

    private void refresh() {
        if (page == THEME || page == UPDATES) return;
        long seen = prefs.getLong("seen", 0);
        String stamp =
                seen == 0
                        ? ""
                        : new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(seen));
        int installed = prefs.getInt("installed", 0), partial = prefs.getInt("partial", 0);
        int stage = prefs.getInt("scanState", 0);
        boolean pending = prefs.getLong(RESCAN, 0) > prefs.getLong("lastScan", 0);
        if (page == DETAILS) {
            connection.setText(app.state);
            build.setText(
                    seen == 0
                            ? "尚未收到启动记录。请在 LSPosed 勾选哔哩哔哩，强行停止应用后重开。"
                            : "哔哩哔哩构建号  " + prefs.getLong("version", 0) + "\n上次同步  " + stamp);
            String desc;
            switch (stage) {
                case CACHED:
                    desc = "已使用上次的匹配结果。";
                    break;
                case SCANNING:
                    desc = "正在后台扫描安装包…";
                    break;
                case SCANNED:
                    desc = "扫描完成，已缓存匹配结果。";
                    break;
                case NO_CACHE:
                    desc = "扫描完成，无法保存缓存。";
                    break;
                case SCAN_FAILED:
                    desc = "扫描失败，已保留可用规则。";
                    break;
                default:
                    desc = "哔哩哔哩首次启动或更新后会自动扫描。";
            }
            scan.setText(pending ? "等待重新扫描。请确认框架已连接，强行停止哔哩哔哩后重开。" : desc);
            for (int i = 0; i <= ADS; i++) {
                boolean ok = enabled(installed, i) && !enabled(partial, i);
                matched[i].setTextColor(ok ? ui.accent : ui.sub);
                matched[i].setText(
                        seen == 0
                                ? "待检测"
                                : ok
                                        ? "已匹配"
                                        : stage == SCANNING
                                                ? "扫描中"
                                                : enabled(installed, i) ? "部分匹配" : "未匹配");
            }
            return;
        }
        int mask = prefs.getInt(MASK, ALL);
        long sum = 0;
        updating = true;
        for (int i = 0; i <= ADS; i++) {
            if (toggles[i].isChecked() != enabled(mask, i)) toggles[i].setChecked(enabled(mask, i));
            if (i == ADS) continue;
            long n = prefs.getLong("total" + i, 0);
            counts[i].setText(number.format(n));
            sum += n;
        }
        updating = false;
        total.setText(number.format(sum));
        int ads = (1 << ADS) - 1;
        all.setText((mask & ads) == ads ? "全部关闭" : "全部开启");
        last.setText(seen == 0 ? "等待哔哩哔哩启动" : "上次同步  " + stamp);
        int complete = Integer.bitCount(installed & ~partial & ALL);
        summary.setText(
                pending
                        ? "等待重新扫描"
                        : seen == 0
                                ? app.state
                                : stage == SCANNING
                                        ? "扫描中"
                                        : stage == SCAN_FAILED
                                                ? "扫描失败"
                                                : complete + " / " + (ADS + 1) + " 项已匹配");
        summary.setTextColor(seen != 0 && complete == ADS + 1 ? ui.accent : ui.sub);
    }

    private void openHost() {
        Intent launch = getPackageManager().getLaunchIntentForPackage(HOST);
        if (launch != null) {
            try {
                startActivity(launch);
                return;
            } catch (RuntimeException ignored) {
            }
        }
        Toast.makeText(this, "无法打开国区哔哩哔哩", Toast.LENGTH_SHORT).show();
    }
}
