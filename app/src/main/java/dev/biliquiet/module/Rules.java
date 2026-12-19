package dev.biliquiet.module;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** No Android dependencies. These keys are also the stable order of counters in IPC v1. */
final class Rules {
    static final String HOST = "tv.danmaku.bili", AUTHORITY = "dev.biliquiet.module.counts";
    static final String GROUP = "settings", MASK = "enabled.v2", LEGACY_MASK = "enabled";
    static final String RESCAN = "rescan";
    static final int SCANNING = 1, CACHED = 2, SCANNED = 3, NO_CACHE = 4, SCAN_FAILED = 5;
    static final int SPLASH = 0,
            PAUSE = 1,
            FEED = 2,
            BANNER = 3,
            RELATED = 4,
            SEARCH = 5,
            DYNAMIC = 6,
            PANEL = 7,
            MENTIONS = 8,
            STORY = 9,
            ADS = 9,
            ALL = (1 << (ADS + 1)) - 1;
    static final String[] NAMES = {
        "启动开屏",
        "播放暂停",
        "首页与热门",
        "播放器下方横幅",
        "相关推荐",
        "搜索结果",
        "动态推广",
        "详情页半屏推广",
        "视频提及推广",
        "竖视频用普通详情页播放"
    };

    // 1.0 stored the Story preference at bit 8. Counter indices 0..7 stay unchanged.
    static int legacyFlags(int value) {
        return (value & 255) | ((value & 256) << 1);
    }

    static int migrate(int value) {
        return legacyFlags(value) | (1 << MENTIONS);
    }

    static boolean enabled(int mask, int rule) {
        return (mask & (1 << rule)) != 0;
    }

    // Preserve the original list and its identity on a no-op. Never edit a shared protobuf.
    static List<?> filter(List<?> items, Predicate<Object> remove) {
        if (items == null || items.isEmpty()) return items;
        ArrayList<Object> out = null;
        int index = 0;
        for (Object item : items) {
            if (item != null && remove.test(item)) {
                if (out == null) out = new ArrayList<>(items.subList(0, index));
            } else if (out != null) out.add(item);
            index++;
        }
        return out == null ? items : out;
    }

    static boolean promo(String type) {
        if (type == null) return false;
        return type.equals("ad")
                || type.startsWith("ad_")
                || type.equals("cm")
                || type.startsWith("cm_")
                || type.equals("commercial");
    }

    private Rules() {}
}
