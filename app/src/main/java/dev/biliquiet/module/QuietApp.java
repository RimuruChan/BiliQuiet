package dev.biliquiet.module;

import android.app.Application;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The separate module app owns all settings. Only rule flags and a scan generation are shared. */
public final class QuietApp extends Application implements XposedServiceHelper.OnServiceListener {
    final ExecutorService writes = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile XposedService service;
    String state = "等待框架连接";
    Runnable listener;
    SharedPreferences local;
    private AppUpdates updates;

    AppUpdates updates() {
        if (updates == null) updates = new AppUpdates(this);
        return updates;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        local = getSharedPreferences("local", MODE_PRIVATE);
        if (!local.contains(Rules.MASK)) {
            boolean previous = local.contains(Rules.PREVIOUS_MASK);
            int oldAds = previous ? 9 : 8;
            int oldMask = local.getInt(previous ? Rules.PREVIOUS_MASK : Rules.LEGACY_MASK, 511);
            local.edit()
                    .putInt(Rules.MASK, Rules.migrate(oldMask, oldAds))
                    .putInt("installed", Rules.legacyFlags(local.getInt("installed", 0), oldAds))
                    .putInt("partial", Rules.legacyFlags(local.getInt("partial", 0), oldAds))
                    .apply();
        }
        XposedServiceHelper.registerListener(this);
    }

    @Override
    public void onServiceBind(XposedService s) {
        service = s;
        publish();
    }

    @Override
    public void onServiceDied(XposedService s) {
        if (service == s) {
            service = null;
            show(null, "框架已断开");
        }
    }

    void show(XposedService s, String value) {
        main.post(
                () -> {
                    if (service != s) return;
                    state = value;
                    if (listener != null) listener.run();
                });
    }

    void setMask(int mask) {
        local.edit().putInt(Rules.MASK, mask).apply();
        publish();
    }

    void rescan() {
        local.edit().putLong(Rules.RESCAN, System.currentTimeMillis()).apply();
        publish();
    }

    void publish() {
        final XposedService s = service;
        if (s == null) return;
        writes.execute(
                () -> {
                    if (s != service) return;
                    try {
                        int mask = local.getInt(Rules.MASK, Rules.ALL);
                        SharedPreferences remote = s.getRemotePreferences(Rules.GROUP);
                        boolean ok =
                                remote.edit()
                                        .putInt(Rules.MASK, mask)
                                        .putLong(Rules.RESCAN, local.getLong(Rules.RESCAN, 0))
                                        .commit();
                        boolean scoped = s.getScope().contains(Rules.HOST);
                        show(
                                s,
                                !ok
                                        ? "设置同步失败"
                                        : (!scoped
                                                ? "尚未勾选哔哩哔哩"
                                                : s.getFrameworkName()
                                                        + "  ·  API "
                                                        + s.getApiVersion()));
                    } catch (Throwable e) {
                        Log.w("BiliQuiet", "Framework service unavailable", e);
                        show(s, "框架同步异常");
                    }
                });
    }
}
