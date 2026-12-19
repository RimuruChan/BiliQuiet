package dev.biliquiet.module;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public final class LocalTest {
    static int checks;

    static void ok(boolean pass, String description) {
        checks++;
        if (!pass) throw new AssertionError(description);
    }

    static void route(String from, String expected) {
        String actual = Routes.ordinary(from);
        ok(Objects.equals(actual, expected), from + " -> " + actual);
        ok(Objects.equals(Routes.ordinary(actual), actual), "idempotence " + actual);
    }

    static void keep(String src) {
        route(src, src);
    }

    public static void main(String[] args) throws Exception {
        route("bilibili://story/12345", "bilibili://video/12345");
        route(
                "bilibili://story/av1122?cid=88&-Arouter=story&t=123#p1",
                "bilibili://video/av1122?cid=88&t=123#p1");
        route(
                "bilibili://story_translucent/123?is_story_play=1&cid=45",
                "bilibili://video/123?cid=45");
        route(
                "bilibili://video/234?-Arouter=story&-Atype=story&cid=2&cid=3",
                "bilibili://video/234?cid=2&cid=3");
        route(
                "bilibili://story/BV1xx411c7mD?%2DAtype=st%6Fry&item=%23%20%2F",
                "bilibili://video/BV1xx411c7mD?item=%23%20%2F");
        route("bilibili://story/0?aid=42&cid=2", "bilibili://video/42?aid=42&cid=2");
        route(
                "bilibili://story?bvid=BV1xx411c7mD&story_mode=1",
                "bilibili://video/BV1xx411c7mD?bvid=BV1xx411c7mD");
        route(
                "https://www.bilibili.com/video/BV1xx411c7mD/?-Atype=story&p=4&t=0",
                "https://www.bilibili.com/video/BV1xx411c7mD/?p=4&t=0");
        route(
                "https://m.bilibili.com/video/av20?cid=4&-Arouter=story",
                "https://m.bilibili.com/video/av20?cid=4");
        route("bilibili://video/123?-Atype=story#p3", "bilibili://video/123#p3");
        keep(null);
        keep("");
        keep("bilibili://story/0");
        keep("bilibili://story/");
        keep("bilibili://story?from=my");
        keep("bilibili://story/playlist/3");
        keep("bilibili://story/unknown?aid=8");
        keep("bilibili://story/NaN");
        keep("bilibili://video/12?x=-Arouter=story&-Atype=other");
        keep("bilibili://video/fullscreen/12/45?story_mode=1");
        keep("bilibili://video/player_web_dialog?-Atype=story");
        keep("bilibili://video/123?target=bilibili%3A%2F%2Fstory%2F123");
        keep("bilibili://video/123#-Arouter=story");
        keep("bilibili://video/12?x=%xx");
        keep("bilibili://live/123?story_mode=1");
        keep("bilibili://bangumi/play/ep12?story_mode=1");
        keep("https://www.bilibili.com.example.org/video/17?-Arouter=story");
        keep("https://elsewhere.invalid/video/12?-Atype=story");
        List<String> list =
                Collections.unmodifiableList(
                        Arrays.asList("av", "ad_inline", null, "ad", "av", "cm_v2"));
        List<?> out = Rules.filter(list, x -> Rules.promo((String) x));
        ok(out.equals(Arrays.asList("av", null, "av")), "order and null");
        ok(list.size() == 6, "original intact");
        ok(Rules.filter(list, x -> false) == list, "identity");
        ok(Rules.filter(null, x -> true) == null, "null");
        ok(
                !Rules.promo("adventure")
                        && !Rules.promo("address")
                        && !Rules.promo("直播推广广告")
                        && !Rules.promo("av"),
                "no title matching");
        Once seen = new Once();
        Object first = new String("a"), second = new String("a");
        ok(seen.first(first) && !seen.first(first) && seen.first(second), "identity vs equals");
        AtomicInteger total = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        Object row = new Object();
        for (int i = 0; i < 2000; i++)
            pool.submit(
                    () -> {
                        if (seen.first(row)) total.incrementAndGet();
                    });
        pool.shutdown();
        ok(pool.awaitTermination(10, TimeUnit.SECONDS) && total.get() == 1, "concurrent dedup");
        for (int i = 0; i <= Rules.ADS; i++)
            ok(Rules.enabled(Rules.ALL, i) && !Rules.enabled(Rules.ALL ^ (1 << i), i), "flag " + i);
        ok(Rules.NAMES.length == Rules.ADS + 1, "rule labels");
        for (int ads : new int[] {8, 9}) {
            for (int old = 0; old < 1 << (ads + 1); old++) {
                int migrated = Rules.migrate(old, ads);
                int originalAds = (1 << ads) - 1;
                ok((migrated & originalAds) == (old & originalAds), "keep existing ad bits");
                ok(Rules.enabled(migrated, Rules.STORY) == Rules.enabled(old, ads), "keep story");
                ok(Rules.enabled(migrated, Rules.TRAFFIC), "enable data promo filter");
                ok(!Rules.enabled(Rules.legacyFlags(old, ads), Rules.TRAFFIC), "no stale match");
                if (ads == 8) ok(Rules.enabled(migrated, Rules.MENTIONS), "enable mentions");
            }
        }
        cache();
        updates();
        System.out.println("Local checks passed: " + checks);
    }

    static void updates() throws Exception {
        ok(UpdateRelease.newer("1.10.0", "1.9.9"), "numeric versions");
        ok(UpdateRelease.newer("2.0.0", "1.99.99"), "major bump");
        for (String bad :
                new String[] {
                    "1.2.0",
                    "1.1.9",
                    "1.3.0-beta",
                    "9.1",
                    "v2.0.0",
                    "9.01.0",
                    "../2.0.0",
                    "2.0.0?x",
                    "9876543210.0.1",
                    null
                }) ok(!UpdateRelease.newer(bad, "1.2.0"), "ignore " + bad);
        long day = 86_400_000L;
        ok(UpdateRelease.due(2 * day, 0, 0), "first automatic check");
        ok(!UpdateRelease.due(2 * day, day + 1, day), "daily check");
        ok(!UpdateRelease.due(2 * day, 0, 2 * day - 1), "retry delay");
        ok(UpdateRelease.due(2 * day, day, day), "next check");
        ok(UpdateRelease.due(day, 2 * day, 2 * day), "clock moved back");
        ok(
                UpdateRelease.assetRedirect(
                        java.net.URI.create(
                                "https://release-assets.githubusercontent.com/abc?token=xyz")),
                "release assets");
        for (String bad :
                new String[] {
                    "http://objects.githubusercontent.com/a",
                    "https://objects.githubusercontent.com.bad.example/a",
                    "https://evil.example@objects.githubusercontent.com/a",
                    "https://objects.githubusercontent.com:444/a",
                    "file:///data/local/tmp/a"
                }) ok(!UpdateRelease.assetRedirect(java.net.URI.create(bad)), "redirect " + bad);
        String sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        UpdateRelease release = new UpdateRelease("1.2.1", sha, 3, "");
        ok(
                release.url()
                        .equals(
                                "https://github.com/RimuruChan/BiliQuiet/releases/download/v1.2.1/BiliQuiet-1.2.1.apk"),
                "release URL");
        AtomicInteger progress = new AtomicInteger();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        release.copy(new ByteArrayInputStream(new byte[] {97, 98, 99}), out, progress::set);
        ok("abc".equals(out.toString("UTF-8")) && progress.get() == 100, "verified copy");
        for (String bad : new String[] {"ab", "abcd", "aba"}) {
            try {
                release.copy(
                        new ByteArrayInputStream(bad.getBytes("UTF-8")),
                        new ByteArrayOutputStream(),
                        null);
                ok(false, "invalid copy");
            } catch (IOException | SecurityException expected) {
                ok(true, "reject corrupt data");
            }
        }
        for (long size : new long[] {0, -1, UpdateRelease.MAX_APK + 1}) {
            try {
                new UpdateRelease("1.2.1", sha, size, "");
                ok(false, "invalid size");
            } catch (IllegalArgumentException expected) {
                ok(true, "reject invalid size");
            }
        }
    }

    static void cache() throws Exception {
        File dir = Files.createTempDirectory("quiet-test").toFile();
        try {
            File base = new File(dir, "base.apk"), split = new File(dir, "feature.apk");
            List<File> files = Arrays.asList(base, split);
            String key = Targets.key(files, 0);
            ok(Targets.load(dir, key) == null, "cache miss");
            Targets t = Targets.baseline();
            t.save(dir, key);
            ok(Targets.load(dir, key).toString().equals(t.toString()), "round trip");
            ok(Targets.load(dir, Targets.key(files, 1)) == null, "rescan generation");
            ok(
                    Targets.load(dir, Targets.key(Collections.singletonList(base), 0)) == null,
                    "split removed");
            Files.write(split.toPath(), new byte[] {1});
            ok(Targets.load(dir, Targets.key(files, 0)) == null, "split replaced");
            Files.write(base.toPath(), new byte[] {2, 3});
            String changed = Targets.key(files, 0);
            ok(!changed.equals(key), "client updated");
            t.save(dir, changed);
            ok(Targets.load(dir, key) == null, "old cache retired");
            ok(Targets.load(dir, changed) != null, "replacement readable");
            t.add(Targets.Slot.UPPER, "AnotherImpl");
            try {
                t.one(Targets.Slot.UPPER);
                ok(false, "unsafe ambiguous selection");
            } catch (ClassNotFoundException expected) {
                ok(true, "ambiguous target skipped");
            }
            for (int i = 0; i < 20; i++) t.add(Targets.Slot.MODE, "video" + i);
            ok(t.all(Targets.Slot.MODE).isEmpty(), "too many candidates");
            for (File f : dir.listFiles())
                if (f.getName().endsWith(".bin")) Files.write(f.toPath(), new byte[] {1});
            ok(Targets.load(dir, changed) == null, "truncated cache");
            try {
                DexIndex.scan(files);
                ok(false, "invalid package");
            } catch (IOException expected) {
                ok(true, "failed scan safe");
            }
        } finally {
            for (File child : dir.listFiles()) Files.deleteIfExists(child.toPath());
            Files.deleteIfExists(dir.toPath());
        }
    }
}
