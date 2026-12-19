package dev.biliquiet.module;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** No Android dependencies. These keys are also the stable order of counters in IPC v1. */
final class Rules {
    static final String HOST = "tv.danmaku.bili", AUTHORITY = "dev.biliquiet.module.counts";
    static final String GROUP = "settings", MASK = "enabled.v3";
    static final String PREVIOUS_MASK = "enabled.v2", LEGACY_MASK = "enabled";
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
            TRAFFIC = 9,
            ADS = 10,
            STORY = ADS,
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
        "播放器免流推广",
        "竖视频用普通详情页播放"
    };

    // Story follows the ad bits (8 in 1.0, 9 in 1.1). Existing counter indices stay fixed.
    static int legacyFlags(int value, int oldAds) {
        int story = enabled(value, oldAds) ? 1 << STORY : 0;
        return (value & ((1 << oldAds) - 1)) | story;
    }

    static int migrate(int value, int oldAds) {
        int newRules = (1 << ADS) - (1 << oldAds);
        return legacyFlags(value, oldAds) | newRules;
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
