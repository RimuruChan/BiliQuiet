package dev.biliquiet.module;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;

/**
 * Write-only IPC for a single scoped main process. No arbitrary keys, settings writes or resets.
 */
public final class CounterProvider extends ContentProvider {
    static final Object LOCK = new Object();

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle args) {
        if (!"report.v1".equals(method)) throw new SecurityException("Caller outside scope");
        try {
            if (getContext().getPackageManager().getPackageUid(Rules.HOST, 0)
                            != Binder.getCallingUid()
                    || !Rules.HOST.equals(getCallingPackage()))
                throw new SecurityException("Invalid caller");
        } catch (android.content.pm.PackageManager.NameNotFoundException ex) {
            throw new SecurityException(ex);
        }
        if (args == null) return null;
        long[] sample = args.getLongArray("sample");
        long run = args.getLong("run");
        long version = args.getLong("version");
        if (run == 0 || sample == null || sample.length != Rules.ADS) return null;
        for (long n : sample) if (n < 0 || n > 100_000_000L) return null;
        SharedPreferences sp = getContext().getSharedPreferences("local", 0);
        synchronized (LOCK) {
            boolean same = sp.getLong("run", 0) == run;
            SharedPreferences.Editor next =
                    sp.edit()
                            .putLong("run", run)
                            .putLong("seen", System.currentTimeMillis())
                            .putLong("version", version)
                            .putInt("scanState", args.getInt("scanState", 0))
                            .putLong("lastScan", args.getLong(Rules.RESCAN, 0))
                            .putInt("installed", args.getInt("installed", 0) & Rules.ALL)
                            .putInt("partial", args.getInt("partial", 0) & Rules.ALL);
            for (int i = 0; i < Rules.ADS; i++) {
                long prev = same ? sp.getLong("prev" + i, 0) : 0;
                if (sample[i] < prev) return null;
                next.putLong("prev" + i, sample[i]);
                next.putLong("total" + i, sp.getLong("total" + i, 0) + sample[i] - prev);
            }
            if (!next.commit()) return null;
        }
        Bundle answer = new Bundle();
        answer.putInt(Rules.MASK, sp.getInt(Rules.MASK, Rules.ALL));
        return answer;
    }

    static void reset(SharedPreferences sp) {
        synchronized (LOCK) {
            SharedPreferences.Editor next = sp.edit();
            for (int i = 0; i < Rules.ADS; i++) next.putLong("total" + i, 0);
            // Keep prev* so a delayed retry does not restore old counts.
            next.apply();
        }
    }

    @Override
    public Cursor query(Uri u, String[] p, String s, String[] a, String o) {
        return null;
    }

    @Override
    public String getType(Uri u) {
        return null;
    }

    @Override
    public Uri insert(Uri u, ContentValues v) {
        return null;
    }

    @Override
    public int delete(Uri u, String s, String[] a) {
        return 0;
    }

    @Override
    public int update(Uri u, ContentValues v, String s, String[] a) {
        return 0;
    }
}
