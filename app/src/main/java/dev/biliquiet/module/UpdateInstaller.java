package dev.biliquiet.module;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;

/** The platform handles user consent, signature enforcement and installation. */
public final class UpdateInstaller extends BroadcastReceiver {
    private static final String RESULT = "dev.biliquiet.module.INSTALL_RESULT";

    static void verify(Context context, File apk, UpdateRelease release) throws IOException {
        if (!apk.isFile() || apk.length() != release.size)
            throw new SecurityException("APK missing");
        PackageManager pm = context.getPackageManager();
        try {
            PackageInfo installed =
                    pm.getPackageInfo(
                            context.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
            PackageInfo candidate =
                    pm.getPackageArchiveInfo(
                            apk.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
            if (!compatible(installed, candidate, release.version))
                throw new SecurityException("Incompatible APK");
        } catch (PackageManager.NameNotFoundException e) {
            throw new IOException(e);
        }
    }

    static boolean compatible(PackageInfo installed, PackageInfo candidate, String version) {
        if (candidate == null
                || candidate.signingInfo == null
                || installed.signingInfo == null
                || !installed.packageName.equals(candidate.packageName)
                || !version.equals(candidate.versionName)
                || !UpdateRelease.newer(version, installed.versionName)
                || candidate.getLongVersionCode() <= installed.getLongVersionCode()) return false;
        Signature[] before = installed.signingInfo.getApkContentsSigners();
        Signature[] after = candidate.signingInfo.getApkContentsSigners();
        return before != null
                && after != null
                && before.length == 1
                && after.length == 1
                && before[0].equals(after[0]);
    }

    static void install(Context context, File apk, UpdateRelease release) throws IOException {
        verify(context, apk, release);
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(
                        PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(context.getPackageName());
        params.setSize(release.size);
        if (Build.VERSION.SDK_INT >= 31)
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
        int id = installer.createSession(params);
        boolean committed = false;
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (FileInputStream in = new FileInputStream(apk);
                    OutputStream out = session.openWrite("base.apk", 0, release.size)) {
                release.copy(in, out, null);
                session.fsync(out);
            }
            Intent result = new Intent(context, UpdateInstaller.class).setAction(RESULT);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent callback = PendingIntent.getBroadcast(context, id, result, flags);
            session.commit(callback.getIntentSender());
            committed = true;
        } finally {
            if (!committed) installer.abandonSession(id);
        }
    }

    @Override
    public void onReceive(Context context, Intent result) {
        if (!RESULT.equals(result.getAction())) return;
        AppUpdates updates = ((QuietApp) context.getApplicationContext()).updates();
        int status =
                result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        Intent confirm = result.getParcelableExtra(Intent.EXTRA_INTENT);
        updates.installResult(status, confirm);
    }
}
