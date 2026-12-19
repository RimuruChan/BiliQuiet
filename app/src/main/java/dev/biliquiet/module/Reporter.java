package dev.biliquiet.module;

import android.app.Application;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLongArray;

/** Target-side state. A hit is always local and O(1), IPC stays off playback/UI threads. */
final class Reporter implements SharedPreferences.OnSharedPreferenceChangeListener {
    private final long run = SystemClock.elapsedRealtimeNanos();
    private final AtomicLongArray counts = new AtomicLongArray(Rules.ADS);
    private final Once[] once = new Once[Rules.ADS];
    private final ScheduledThreadPoolExecutor worker =
            new ScheduledThreadPoolExecutor(
                    1,
                    r -> {
                        Thread thread = new Thread(r, "BiliQuiet-stats");
                        thread.setDaemon(true);
                        return thread;
                    });
    private volatile int mask = Rules.ALL;
    private SharedPreferences remote;
    private Application host;
    private boolean queued;
    private int failures;
    private long version;
    volatile int installed, partial;
    private volatile int scanState;
    private volatile long generation;

    long requestedScan() {
        try {
            return remote == null ? 0 : remote.getLong(Rules.RESCAN, 0);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    synchronized void adaptation(int state, long requested) {
        generation = requested;
        scanState = state;
        schedule(0);
    }

    Reporter() {
        for (int i = 0; i < once.length; i++) once[i] = new Once();
        worker.setKeepAliveTime(15, TimeUnit.SECONDS);
        worker.allowCoreThreadTimeOut(true);
    }

    void bind(SharedPreferences preferences) {
        remote = preferences;
        preferences.registerOnSharedPreferenceChangeListener(this);
        onSharedPreferenceChanged(preferences, Rules.MASK);
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
        if (sp.contains(Rules.MASK)) mask = sp.getInt(Rules.MASK, Rules.ALL);
        else if (sp.contains(Rules.PREVIOUS_MASK))
            mask = Rules.migrate(sp.getInt(Rules.PREVIOUS_MASK, 1023), 9);
        else mask = Rules.migrate(sp.getInt(Rules.LEGACY_MASK, 511), 8);
    }

    synchronized void attach(Application app) {
        if (host != null) return;
        host = app;
        schedule(0);
    }

    boolean enabled(int rule) {
        return Rules.enabled(mask, rule);
    }

    void hit(int rule, Object identity) {
        if (once[rule].first(identity)) {
            counts.incrementAndGet(rule);
            schedule(240);
        }
    }

    private synchronized void schedule(long delay) {
        if (host == null || queued) return;
        queued = true;
        worker.schedule(this::send, delay, TimeUnit.MILLISECONDS);
    }

    private void send() {
        synchronized (this) {
            queued = false;
        }
        try {
            if (version == 0)
                version =
                        host.getPackageManager().getPackageInfo(Rules.HOST, 0).getLongVersionCode();
            long[] sample = new long[Rules.ADS];
            for (int i = 0; i < sample.length; i++) sample[i] = counts.get(i);
            Bundle b = new Bundle();
            b.putLong("run", run);
            b.putLong("version", version);
            b.putLongArray("sample", sample);
            b.putInt("scanState", scanState);
            b.putLong(Rules.RESCAN, generation);
            b.putInt("installed", installed);
            b.putInt("partial", partial);
            Bundle reply =
                    host.getContentResolver()
                            .call(Uri.parse("content://" + Rules.AUTHORITY), "report.v1", null, b);
            if (reply == null || !reply.containsKey(Rules.MASK)) throw new IllegalStateException();
            if (remote == null || !remote.contains(Rules.MASK))
                mask = reply.getInt(Rules.MASK, Rules.ALL);
            failures = 0;
        } catch (Throwable e) {
            if (failures++ == 0)
                Log.w("BiliQuiet", "Statistics unavailable: " + e.getClass().getSimpleName());
            if (failures <= 4) schedule(1000L << failures);
        }
    }
}
