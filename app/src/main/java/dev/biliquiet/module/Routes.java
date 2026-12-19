package dev.biliquiet.module;

import java.net.URLDecoder;
import java.util.regex.Pattern;

final class Routes {
    private static final Pattern ID =
            Pattern.compile("(?:[aA][vV])?[1-9][0-9]{0,18}|[Bb][Vv][0-9a-zA-Z]{10}");

    private static String decode(String value) {
        try {
            return URLDecoder.decode(value, "UTF-8");
        } catch (Exception e) {
            return value;
        }
    }

    // Retain query order, repeats, encoding, section, timestamps and cid. Ignore channel-only
    // entries.
    static String ordinary(String src) {
        if (src == null || src.length() > 131072) return src;
        boolean story =
                src.startsWith("bilibili://story/")
                        || src.startsWith("bilibili://story_translucent/")
                        || src.startsWith("bilibili://story?");
        boolean normal = src.startsWith("bilibili://video/") || src.startsWith("bilibili://video?");
        boolean web =
                src.startsWith("https://www.bilibili.com/video/")
                        || src.startsWith("https://m.bilibili.com/video/")
                        || src.startsWith("http://www.bilibili.com/video/")
                        || src.startsWith("http://m.bilibili.com/video/");
        if (!story && !normal && !web) return src;
        int hash = src.indexOf('#');
        int end = hash < 0 ? src.length() : hash;
        int q = src.indexOf('?');
        if (q < 0 || q > end) q = end;
        String base = src.substring(0, q);
        int start = web ? base.indexOf("/video/") + 7 : base.indexOf('/', 11) + 1;
        String path = start == 0 ? "" : base.substring(start);
        if (path.endsWith("/")) path = path.substring(0, path.length() - 1);
        if (!path.isEmpty() && !path.equals("0") && !ID.matcher(path).matches()) return src;
        String id = ID.matcher(path).matches() ? path : null;
        boolean changed = story;
        StringBuilder query = new StringBuilder();
        if (q < end) {
            boolean any = false;
            for (String pair : src.substring(q + 1, end).split("&", -1)) {
                int eq = pair.indexOf('=');
                String key = decode(eq < 0 ? pair : pair.substring(0, eq));
                String value = eq < 0 ? "" : decode(pair.substring(eq + 1));
                if (id == null
                        && (key.equals("aid") || key.equals("avid") || key.equals("bvid"))
                        && ID.matcher(value).matches()) id = value;
                boolean designated =
                        (key.equals("-Arouter") || key.equals("-Atype"))
                                && value.equalsIgnoreCase("story");
                boolean explicit =
                        (key.equals("is_story_play")
                                        || key.equals("story_mode")
                                        || key.equals("is_story"))
                                && (value.equals("1") || value.equalsIgnoreCase("true"));
                if (designated || explicit) {
                    changed = true;
                    continue;
                }
                if (any) query.append('&');
                any = true;
                query.append(pair);
            }
        }
        if (id == null || !changed) return src;
        if (story) base = "bilibili://video/" + id;
        return base + (query.length() == 0 ? "" : "?" + query) + src.substring(end);
    }

    private Routes() {}
}
