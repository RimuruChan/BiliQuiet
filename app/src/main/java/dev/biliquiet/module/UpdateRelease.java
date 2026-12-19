package dev.biliquiet.module;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.function.IntConsumer;

/** The updater accepts only the stable release format produced by this project's workflow. */
final class UpdateRelease {
    static final String REPO = "RimuruChan/BiliQuiet";
    static final String PAGE = "https://github.com/" + REPO + "/releases";
    static final String LATEST = "https://api.github.com/repos/" + REPO + "/releases/latest";
    static final long MAX_APK = 32L * 1024 * 1024;
    final String version, digest, notes;
    final long size;

    UpdateRelease(String version, String digest, long size, String notes) {
        if (!validVersion(version) || !digest.matches("[0-9a-f]{64}") || size < 1 || size > MAX_APK)
            throw new IllegalArgumentException("Invalid release metadata");
        this.version = version;
        this.digest = digest;
        this.size = size;
        this.notes = notes.substring(0, Math.min(3000, notes.length()));
    }

    static boolean validVersion(String version) {
        return version != null
                && version.matches("(?:0|[1-9][0-9]{0,8})(?:\\.(?:0|[1-9][0-9]{0,8})){2}");
    }

    static boolean newer(String candidate, String installed) {
        if (!validVersion(candidate) || !validVersion(installed)) return false;
        String[] a = candidate.split("\\."), b = installed.split("\\.");
        for (int i = 0; i < 3; i++) {
            int delta = Integer.parseInt(a[i]) - Integer.parseInt(b[i]);
            if (delta != 0) return delta > 0;
        }
        return false;
    }

    static boolean due(long now, long checked, long attempted) {
        return (now < checked || now - checked >= 86_400_000L)
                && (now < attempted || now - attempted >= 3_600_000L);
    }

    String url() {
        return PAGE + "/download/v" + version + "/BiliQuiet-" + version + ".apk";
    }

    static boolean assetRedirect(URI uri) {
        String host = uri.getHost();
        return "https".equalsIgnoreCase(uri.getScheme())
                && uri.getRawUserInfo() == null
                && (uri.getPort() == -1 || uri.getPort() == 443)
                && ("release-assets.githubusercontent.com".equalsIgnoreCase(host)
                        || "objects.githubusercontent.com".equalsIgnoreCase(host));
    }

    // The same routine checks the incoming stream and rechecks the cached file before installation.
    void copy(InputStream in, OutputStream out, IntConsumer progress) throws IOException {
        MessageDigest hash;
        try {
            hash = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        byte[] buffer = new byte[16384];
        long total = 0;
        int last = -1;
        for (int n; (n = in.read(buffer)) != -1; ) {
            total += n;
            if (total > size) throw new SecurityException("Oversized APK");
            hash.update(buffer, 0, n);
            out.write(buffer, 0, n);
            int percent = (int) (total * 100 / size);
            if (progress != null && percent != last) progress.accept(percent);
            last = percent;
        }
        if (total != size) throw new IOException("Incomplete APK");
        StringBuilder actual = new StringBuilder(64);
        for (byte b : hash.digest()) actual.append(String.format(Locale.ROOT, "%02x", b & 255));
        if (!digest.equals(actual.toString())) throw new SecurityException("APK digest mismatch");
    }
}
