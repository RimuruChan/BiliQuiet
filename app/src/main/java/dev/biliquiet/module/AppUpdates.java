package dev.biliquiet.module;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** State is owned by the module process and stays alive when a settings screen is recreated. */
final class AppUpdates {
    enum Task {
        IDLE,
        CHECK,
        DOWNLOAD,
        INSTALL
    }

    private final Context context;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final File apk;
    Runnable listener;
    Task task = Task.IDLE;
    UpdateRelease release;
    int progress;
    String message = "";
    private Intent pending;

    AppUpdates(Context context) {
        this.context = context;
        prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE);
        apk = new File(context.getCacheDir(), "BiliQuiet-update.apk");
        String latest = prefs.getString("version", "");
        if (UpdateRelease.newer(latest, BuildConfig.VERSION_NAME)) {
            try {
                release =
                        new UpdateRelease(
                                latest,
                                prefs.getString("digest", ""),
                                prefs.getLong("size", 0),
                                prefs.getString("notes", ""));
            } catch (IllegalArgumentException ignored) {
                prefs.edit().remove("checked").remove("version").apply();
            }
        }
        if (release == null && apk.exists()) apk.delete();
    }

    boolean automatic() {
        return prefs.getBoolean("automatic", true);
    }

    void automatic(boolean enabled) {
        prefs.edit().putBoolean("automatic", enabled).apply();
        if (enabled) check(false);
    }

    boolean busy() {
        return task != Task.IDLE;
    }

    boolean ready() {
        return release != null
                && release.digest.equals(prefs.getString("downloaded", ""))
                && apk.isFile()
                && apk.length() == release.size;
    }

    boolean hasConfirmation() {
        return pending != null;
    }

    long checked() {
        return prefs.getLong("checked", 0);
    }

    private void changed() {
        if (listener != null) listener.run();
    }

    private void finish(String text) {
        task = Task.IDLE;
        message = text;
        changed();
    }

    void check(boolean manual) {
        long now = System.currentTimeMillis();
        if (busy() || pending != null) return;
        if (!manual
                && (!automatic()
                        || !UpdateRelease.due(now, checked(), prefs.getLong("attempted", 0))))
            return;
        prefs.edit().putLong("attempted", now).apply();
        task = Task.CHECK;
        message = "正在检查更新…";
        changed();
        io.execute(
                () -> {
                    try {
                        UpdateRelease found = UpdateClient.latest(BuildConfig.VERSION_NAME);
                        main.post(
                                () -> {
                                    release = found;
                                    SharedPreferences.Editor next =
                                            prefs.edit()
                                                    .putLong("checked", System.currentTimeMillis());
                                    if (!ready()) {
                                        apk.delete();
                                        next.remove("downloaded");
                                    }
                                    if (found == null)
                                        next.remove("version")
                                                .remove("digest")
                                                .remove("size")
                                                .remove("notes");
                                    else
                                        next.putString("version", found.version)
                                                .putString("digest", found.digest)
                                                .putLong("size", found.size)
                                                .putString("notes", found.notes);
                                    next.apply();
                                    finish(found == null ? "已是最新版本" : "");
                                });
                    } catch (Exception error) {
                        main.post(() -> finish("检查失败，请确认能访问 GitHub 后重试。"));
                    }
                });
    }

    void download() {
        if (busy() || release == null || ready()) return;
        UpdateRelease target = release;
        task = Task.DOWNLOAD;
        progress = 0;
        message = "";
        changed();
        io.execute(
                () -> {
                    File part = new File(context.getCacheDir(), "BiliQuiet-update.part.apk");
                    try {
                        UpdateClient.download(
                                target,
                                part,
                                n ->
                                        main.post(
                                                () -> {
                                                    progress = n;
                                                    changed();
                                                }));
                        UpdateInstaller.verify(context, part, target);
                        if (!part.renameTo(apk)) throw new IOException("Cannot store update");
                        main.post(
                                () -> {
                                    prefs.edit().putString("downloaded", target.digest).apply();
                                    finish("");
                                });
                    } catch (SecurityException e) {
                        main.post(() -> finish("安装包校验失败，请重新检查更新。"));
                    } catch (Exception e) {
                        main.post(() -> finish("下载失败，请检查网络和可用空间后重试。"));
                    } finally {
                        part.delete();
                    }
                });
    }

    void install() {
        if (busy()) return;
        if (pending != null) {
            confirmInstall();
            return;
        }
        if (!ready()) {
            finish("缓存已清理，请重新下载。");
            return;
        }
        UpdateRelease target = release;
        task = Task.INSTALL;
        message = "正在校验安装包…";
        changed();
        io.execute(
                () -> {
                    try {
                        UpdateInstaller.install(context, apk, target);
                    } catch (SecurityException e) {
                        main.post(
                                () -> {
                                    prefs.edit().remove("downloaded").apply();
                                    apk.delete();
                                    finish("安装包校验失败，请重新下载。");
                                });
                    } catch (Exception e) {
                        main.post(() -> finish("无法启动安装，请检查安装权限和可用空间。"));
                    }
                });
    }

    void installResult(int status, Intent confirm) {
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION && confirm != null) {
            pending = confirm;
            if (listener != null && task == Task.INSTALL) confirmInstall();
            else finish("请继续安装并在系统弹窗中确认。");
            return;
        }
        pending = null;
        if (status == PackageInstaller.STATUS_SUCCESS) {
            apk.delete();
            prefs.edit().remove("downloaded").apply();
            finish("更新已安装，请强行停止并重新打开哔哩哔哩。");
        } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
            finish("已取消安装，安装包已保留。");
        } else if (status == PackageInstaller.STATUS_FAILURE_BLOCKED) {
            finish("系统阻止了安装，请检查安装权限。");
        } else finish("安装未完成，请重试。");
    }

    private void confirmInstall() {
        try {
            context.startActivity(pending.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            pending = null;
            finish("");
        } catch (RuntimeException e) {
            finish("请返回留白，点「继续安装」。");
        }
    }
}
