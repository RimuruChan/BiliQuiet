package dev.biliquiet.module;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.function.IntConsumer;

import javax.net.ssl.HttpsURLConnection;

/** Only the module settings app makes requests. No token, device or client details are included. */
final class UpdateClient {
    private static final int MAX_JSON = 512 * 1024;

    static UpdateRelease parse(String json, String current) throws JSONException {
        JSONObject reply = new JSONObject(json);
        if (reply.getBoolean("draft") || reply.getBoolean("prerelease"))
            throw new JSONException("Expected a public stable release");
        String tag = reply.getString("tag_name");
        if (!tag.startsWith("v") || !UpdateRelease.validVersion(tag.substring(1)))
            throw new JSONException("Invalid version");
        String version = tag.substring(1);
        if (!UpdateRelease.newer(version, current)) return null;
        JSONArray assets = reply.getJSONArray("assets");
        String expected = "BiliQuiet-" + version + ".apk";
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            if (!expected.equals(asset.getString("name"))
                    || !"uploaded".equals(asset.optString("state"))) continue;
            String digest = asset.getString("digest");
            if (!digest.startsWith("sha256:")) throw new JSONException("Missing SHA-256");
            UpdateRelease release =
                    new UpdateRelease(
                            version,
                            digest.substring(7),
                            asset.getLong("size"),
                            reply.optString("body", ""));
            if (!release.url().equals(asset.getString("browser_download_url")))
                throw new SecurityException("Unexpected asset URL");
            return release;
        }
        throw new JSONException("Missing release APK");
    }

    static UpdateRelease latest(String current) throws IOException, JSONException {
        ByteArrayOutputStream json = new ByteArrayOutputStream();
        fetch(
                null,
                in -> {
                    byte[] bytes = new byte[8192];
                    for (int n; (n = in.read(bytes)) != -1; ) {
                        if (n + json.size() > MAX_JSON) throw new IOException("Oversized response");
                        json.write(bytes, 0, n);
                    }
                });
        return parse(json.toString(StandardCharsets.UTF_8.name()), current);
    }

    static void download(UpdateRelease release, File target, IntConsumer progress)
            throws IOException {
        fetch(
                release,
                in -> {
                    try (FileOutputStream out = new FileOutputStream(target)) {
                        release.copy(in, out, progress);
                    }
                });
    }

    private interface Reader {
        void read(InputStream in) throws IOException;
    }

    private static void fetch(UpdateRelease release, Reader reader) throws IOException {
        URI uri = URI.create(release == null ? UpdateRelease.LATEST : release.url());
        for (int i = 0; i < 4; i++) {
            HttpsURLConnection connection = (HttpsURLConnection) uri.toURL().openConnection();
            try {
                connection.setConnectTimeout(12000);
                connection.setReadTimeout(20000);
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setRequestProperty("User-Agent", "BiliQuiet");
                connection.setRequestProperty(
                        "Accept",
                        release == null
                                ? "application/vnd.github+json"
                                : "application/octet-stream");
                int code = connection.getResponseCode();
                if (release != null
                        && (code == 301
                                || code == 302
                                || code == 303
                                || code == 307
                                || code == 308)) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new IOException("Missing redirect");
                    uri = uri.resolve(location);
                    if (!UpdateRelease.assetRedirect(uri))
                        throw new SecurityException("Untrusted redirect");
                    continue;
                }
                if (code != 200) throw new IOException("GitHub HTTP " + code);
                try (InputStream in = connection.getInputStream()) {
                    reader.read(in);
                }
                return;
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }

    private UpdateClient() {}
}
