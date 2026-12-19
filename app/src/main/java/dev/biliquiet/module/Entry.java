package dev.biliquiet.module;

import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.util.Log;

import io.github.libxposed.api.XposedModule;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public final class Entry extends XposedModule {
    private boolean ready;

    @Override
    public synchronized void onPackageReady(PackageReadyParam param) {
        if (ready
                || !param.isFirstPackage()
                || !Rules.HOST.equals(param.getPackageName())
                || !Rules.HOST.equals(Application.getProcessName())) return;
        ready = true;
        Reporter reporter = new Reporter();
        try {
            reporter.bind(getRemotePreferences(Rules.GROUP));
        } catch (Throwable e) {
            log(Log.WARN, "BiliQuiet", "Remote preferences unavailable", e);
        }
        Hooks hooks =
                new Hooks(
                        param.getClassLoader(),
                        reporter,
                        (target, interceptor) ->
                                hook(target)
                                        .setExceptionMode(ExceptionMode.PROTECTIVE)
                                        .intercept(interceptor),
                        message -> log(Log.WARN, "BiliQuiet", message));
        ApplicationInfo info = param.getApplicationInfo();
        List<File> apks = new ArrayList<>();
        apks.add(new File(info.sourceDir));
        if (info.splitSourceDirs != null)
            for (String path : info.splitSourceDirs) apks.add(new File(path));
        File dir = new File(info.dataDir, "code_cache");
        long generation = reporter.requestedScan();
        String key = Targets.key(apks, generation);
        Targets cached = null;
        try {
            cached = Targets.load(dir, key);
        } catch (RuntimeException ignored) {
            /* Restricted cache access. */
        }
        if (cached != null) {
            hooks.install(info.className, cached, false);
            reporter.adaptation(Rules.CACHED, generation);
            return;
        }
        // Install stable entry points immediately. Never decompress the APK on the launch thread.
        boolean known = Targets.isBaseline(apks);
        reporter.adaptation(Rules.SCANNING, generation);
        hooks.install(info.className, known ? Targets.baseline() : new Targets(), !known);
        Thread scan =
                new Thread(
                        () -> {
                            try {
                                android.os.Process.setThreadPriority(
                                        android.os.Process.THREAD_PRIORITY_BACKGROUND);
                                Targets result = DexIndex.scan(apks);
                                hooks.install(info.className, result, false);
                                try {
                                    result.save(dir, key);
                                    reporter.adaptation(Rules.SCANNED, generation);
                                } catch (Exception failure) {
                                    reporter.adaptation(Rules.NO_CACHE, generation);
                                }
                                log(
                                        Log.INFO,
                                        "BiliQuiet",
                                        "Installed="
                                                + reporter.installed
                                                + " partial="
                                                + reporter.partial);
                            } catch (Throwable failure) {
                                reporter.adaptation(Rules.SCAN_FAILED, generation);
                                log(
                                        Log.WARN,
                                        "BiliQuiet",
                                        "Scan failed: " + failure.getClass().getSimpleName());
                            }
                        },
                        "BiliQuiet-index");
        scan.setDaemon(true);
        scan.start();
    }
}
