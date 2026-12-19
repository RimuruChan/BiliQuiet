package dev.biliquiet.module;

import static dev.biliquiet.module.Rules.*;

import dalvik.system.PathClassLoader;

import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedInterface.Hooker;

import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLongArray;

/**
 * Runs in an isolated test AVD with the unmodified, uninstalled APK as a class path. The registry
 * invokes the real module callbacks with a simulated libxposed chain. No system-wide injection or
 * LSPosed installation is performed by this program.
 */
public final class ArtSmoke {
    static ClassLoader target;
    static final Map<Executable, Hooker> registry = new LinkedHashMap<>();
    static final Reporter state = new Reporter();
    static int passed;

    static Class<?> type(String n) throws Exception {
        return target.loadClass(n);
    }

    static Object construct(String n) throws Exception {
        return type(n).getDeclaredConstructor().newInstance();
    }

    static Object read(Object obj, String n) throws Exception {
        Method m = obj.getClass().getMethod(n);
        m.setAccessible(true);
        return m.invoke(obj);
    }

    static class Call implements Chain {
        final Executable member;
        final Object receiver;
        final Object[] args;
        int calls;
        boolean fake;
        Object result;

        Call(Executable m, Object receiver, Object... args) {
            member = m;
            this.receiver = receiver;
            this.args = args;
        }

        public Executable getExecutable() {
            return member;
        }

        public Object getThisObject() {
            return receiver;
        }

        public List<Object> getArgs() {
            return Arrays.asList(args);
        }

        public Object getArg(int i) {
            return args[i];
        }

        public Object proceed() throws Throwable {
            return proceed(args);
        }

        public Object proceed(Object[] a) throws Throwable {
            return proceedWith(receiver, a);
        }

        public Object proceedWith(Object obj) throws Throwable {
            return proceedWith(obj, args);
        }

        public Object proceedWith(Object obj, Object[] a) throws Throwable {
            if (++calls > 1) throw new AssertionError("duplicate proceed");
            if (fake) return result;
            if (member instanceof Constructor) return ((Constructor<?>) member).newInstance(a);
            return ((Method) member).invoke(obj, a);
        }

        Object apply() throws Throwable {
            return registry.get(member).intercept(this);
        }
    }

    static Executable lookup(String owner, String name) {
        for (Executable e : registry.keySet())
            if (e.getDeclaringClass().getName().equals(owner)
                    && (e instanceof Constructor ? "<init>" : e.getName()).equals(name)) return e;
        throw new AssertionError("missing " + owner + "." + name);
    }

    static Object run(Object o, String method, Object... params) throws Throwable {
        return new Call(lookup(o.getClass().getName(), method), o, params).apply();
    }

    static void check(boolean flag, String what) {
        if (!flag) throw new AssertionError(what);
        passed++;
    }

    static long count(int rule) throws Exception {
        Field f = Reporter.class.getDeclaredField("counts");
        f.setAccessible(true);
        return ((AtomicLongArray) f.get(state)).get(rule);
    }

    static void pb(String cls, String name, int r, int field, int... payload) throws Throwable {
        byte tag = (byte) ((field << 3) | 2);
        byte[] bytes = new byte[6 + payload.length];
        bytes[0] = bytes[2] = bytes[4 + payload.length] = tag;
        bytes[3] = (byte) payload.length;
        for (int i = 0; i < payload.length; i++) bytes[4 + i] = (byte) payload[i];
        Object object = type(cls).getMethod("parseFrom", byte[].class).invoke(null, (Object) bytes);
        List<?> raw = (List<?>) read(object, "get" + name + "List");
        long before = count(r);
        List<?> filtered = (List<?>) run(object, "get" + name + "List");
        check(
                raw.size() == 3 && filtered.size() == 2 && filtered.get(1) == raw.get(2),
                name + " order");
        check((int) run(object, "get" + name + "Count") == 2, name + " count");
        check(run(object, "get" + name, 1) == raw.get(2), name + " index");
        check(
                ((List<?>) run(object, "get" + name + "OrBuilderList")).size() == 2,
                name + " builder");
        check(count(r) == before + 1, name + " exactly once");
        check(((List<?>) read(object, "get" + name + "List")).size() == 3, name + " immutable");
    }

    static Object parse(String name, int... input) throws Exception {
        byte[] b = new byte[input.length];
        for (int i = 0; i < b.length; i++) b[i] = (byte) input[i];
        return type("com.bapis.bilibili.app.viewunite.common." + name)
                .getMethod("parseFrom", byte[].class)
                .invoke(null, (Object) b);
    }

    static void gameMentions() throws Throwable {
        String prefix = "com.bapis.bilibili.app.viewunite.common.";
        long before = count(MENTIONS);
        // Module field 53 -> VideoMentions -> game group with a commercial game card.
        Object single = parse("Module", 170, 3, 10, 10, 8, 18, 4, 18, 2, 56, 1, 24, 1);
        Object section = read(single, "getVideoMentions");
        check((boolean) read(single, "hasVideoMentions"), "original section");
        check(!(boolean) run(single, "hasVideoMentions"), "empty title hidden");
        check(((List<?>) run(section, "getMentionsList")).isEmpty(), "game removed");
        check((int) run(section, "getMentionsCount") == 0, "game count");
        check(count(MENTIONS) == before + 1, "single game counted once");
        Object mixed = parse("Module", 170, 3, 12, 10, 6, 18, 2, 18, 0, 24, 1, 10, 2, 24, 2);
        Object groups = read(mixed, "getVideoMentions");
        check((boolean) run(mixed, "hasVideoMentions"), "retain a mixed section");
        check(((List<?>) run(groups, "getMentionsOrBuilderList")).size() == 1, "normal entry kept");
        check((int) read(run(groups, "getMentions", 0), "getMTypeValue") == 2, "streamer retained");
        check(count(MENTIONS) == before + 2, "game without commercial flag");
        Object untyped = parse("VideoMentions", 10, 4, 18, 2, 18, 0);
        check(((List<?>) run(untyped, "getMentionsList")).isEmpty(), "untyped game");
        // Mention.cm is field 4. Its map is field 6 (wire tag 50).
        Object cm = parse("VideoMentions", 10, 8, 34, 6, 50, 4, 10, 2, 99, 109);
        Object first = ((List<?>) read(cm, "getMentionsList")).get(0);
        check((int) read(read(first, "getCm"), "getCmCount") == 1, "map fixture");
        Object empty = parse("VideoMentions", 10, 2, 34, 0);
        check(((List<?>) run(empty, "getMentionsList")).size() == 1, "empty cm preserved");
        check(((List<?>) run(cm, "getMentionsList")).isEmpty(), "commercial map");
        Object k = construct(prefix + "KVideoMentions");
        Object game = construct(prefix + "KMention"), other = construct(prefix + "KMention");
        put(
                game,
                "c",
                type(prefix + "KMentionType$MENTION_TYPE_GAME").getField("INSTANCE").get(null));
        put(k, "a", Arrays.asList(game, other));
        List<?> out = (List<?>) run(k, "getMentions");
        check(out.size() == 1 && out.get(0) == other, "Kotlin group filter");
        Field mask = Reporter.class.getDeclaredField("mask");
        mask.setAccessible(true);
        mask.setInt(state, ALL ^ (1 << MENTIONS));
        try {
            check((boolean) run(single, "hasVideoMentions"), "disabled section");
            check(((List<?>) run(section, "getMentionsList")).size() == 1, "disabled group");
        } finally {
            mask.setInt(state, ALL);
        }
    }

    static void home() throws Throwable {
        String peg = "com.bilibili.pegasus.";
        Object ad = type(peg + "BizType").getField("AD").get(null);
        Object norm = type(peg + "BizType").getField("PEGASUS").get(null);
        Class<?>[] interfaces = {type(peg + "PegasusHolderData")};
        Object a = Proxy.newProxyInstance(target, interfaces, (o, m, b) -> ad);
        Object b = Proxy.newProxyInstance(target, interfaces, (o, m, z) -> norm);
        Object data = construct(peg + "data.base.PegasusResponse");
        Field list = type(peg + "data.base.PegasusResponse").getDeclaredField("a");
        list.setAccessible(true);
        list.set(data, Arrays.asList(b, a, b));
        long start = count(FEED);
        check(((List<?>) run(data, "getItems")).size() == 2, "pegasus");
        check(
                ((List<?>) run(data, "getItems")).size() == 2 && count(FEED) == start + 1,
                "feed dedup");
        Field mask = Reporter.class.getDeclaredField("mask");
        mask.setAccessible(true);
        mask.setInt(state, 0);
        check(
                ((List<?>) run(data, "getItems")).size() == 3 && count(FEED) == start + 1,
                "feed disabled");
        mask.setInt(state, ALL);
    }

    static void routes() throws Throwable {
        String u = "com.bilibili.lib.brouter.uri.Uri";
        Object parser = type(u).getField("Companion").get(null);
        Object uri =
                parser.getClass()
                        .getMethod("parse", String.class)
                        .invoke(parser, "bilibili://story/24680?-Arouter=story&cid=21&t=135");
        Call chain =
                new Call(
                        lookup(
                                "com.bilibili.lib.brouter.api.internal.DefaultRouteRequest$a",
                                "<init>"),
                        null,
                        uri);
        Object request = chain.apply();
        check(
                read(request, "getTargetUri").toString().equals("bilibili://video/24680"),
                "real BRouter builder");
    }

    static void pause() throws Throwable {
        String p = "kntr.app.ad.biz.videodetail.pausedpage.";
        Object dto = construct("com.bapis.bilibili.ad.v1.KSourceContentDto");
        Object wrap =
                type("kntr.common.ad.source.KSourceContentWrapper")
                        .getConstructor(dto.getClass())
                        .newInstance(dto);
        Object source = type(p + "AdPausedPageData$Source").getField("PLAY_PAUSE").get(null);
        Constructor<?> ctor = type(p + "AdPausedPageData").getDeclaredConstructors()[0];
        Object data = ctor.newInstance(wrap, null, Collections.emptyList(), source);
        Class<?> kind =
                type(
                        "kntr.app.ad.base.protocol.biz.vd.pausedpage.IAdPausedPageRequestResult$ResultType");
        Executable cb = lookup(p + "b$b", "<init>");
        Object marked =
                new Call(cb, null, data, kind.getField("AD").get(null), null, null, null, null)
                        .apply();
        check(
                read(marked, "getData") == null
                        && read(marked, "getResultType") == kind.getField("NO_AD").get(null),
                "pause result");
        Object stock =
                new Call(cb, null, data, kind.getField("STOCK").get(null), null, null, null, null)
                        .apply();
        check(read(stock, "getData") == data && count(PAUSE) == 1, "non-ad stock");
    }

    static void traffic() throws Throwable {
        Object unit = type("kotlin.Unit").getField("INSTANCE").get(null);
        Field mask = Reporter.class.getDeclaredField("mask");
        mask.setAccessible(true);
        for (String player : new String[] {"theseus", "theseus2"}) {
            String prefix = "com.bilibili.ship." + player + ".united.player.mediaplay.network."
                    + "NetworkShowToastService$";
            String guide = prefix + "showFreeDataGuideToast$" + (player.equals("theseus") ? 4 : 2);
            Executable display = lookup(guide, "invokeSuspend");
            for (Executable method : registry.keySet()) {
                String owner = method.getDeclaringClass().getName();
                if (owner.startsWith(prefix))
                    check(method == display, "leave cellular notices and eligibility checks alone");
            }
            Constructor<?> ctor = type(guide).getDeclaredConstructors()[0];
            ctor.setAccessible(true);
            Object job = ctor.newInstance(new Object[ctor.getParameterCount()]);
            long start = count(TRAFFIC);
            Call blocked = new Call(display, job, unit);
            check(blocked.apply() == unit && blocked.calls == 0, "skip free data promotion");
            check(blocked.apply() == unit && count(TRAFFIC) == start + 1, "one count per job");
            try {
                mask.setInt(state, ALL ^ (1 << TRAFFIC));
                Call off = new Call(display, job, unit);
                off.fake = true;
                off.apply();
                check(off.calls == 1, "disabled filter");
            } finally {
                mask.setInt(state, ALL);
            }
            Call failure = new Call(display, job, new Object());
            failure.fake = true;
            failure.apply();
            check(failure.calls == 1, "do not swallow coroutine failures");
            put(job, "label", 1);
            Call resume = new Call(display, job, unit);
            resume.fake = true;
            resume.apply();
            check(resume.calls == 1 && count(TRAFFIC) == start + 1, "let existing guide finish");
        }
    }

    static void display() throws Throwable {
        Class<?> sources = type("tv.danmaku.bili.splash.ad.model.SplashSource");
        Call splash =
                new Call(
                        lookup("tv.danmaku.bili.splash.ad.core.SplashManager", "a"),
                        null,
                        false,
                        sources.getField("HOT").get(null));
        splash.fake = true;
        splash.result = construct("tv.danmaku.bili.splash.ad.model.SplashOrder");
        check(splash.apply() == null && count(SPLASH) == 1, "splash");
        Call empty = new Call(splash.member, null, false, null);
        empty.fake = true;
        check(empty.apply() == null && count(SPLASH) == 1, "empty splash");
        Call pre = new Call(splash.member, null, false, sources.getField("COLD").get(null));
        pre.fake = true;
        pre.result = construct("tv.danmaku.bili.splash.ad.model.SplashOrder");
        check(pre.apply() == pre.result && count(SPLASH) == 1, "no counting preload");
        Call selected =
                new Call(
                        lookup("tv.danmaku.bili.MainActivitySplashComponentExtKt", "a"),
                        null,
                        (Object) null);
        selected.fake = true;
        selected.result = pre.result;
        check(selected.apply() == null && count(SPLASH) == 2, "final cold selection");
        Executable banner = lookup("alw0$e", "getUpperAdView");
        Call carousel =
                new Call(
                        banner,
                        null,
                        null,
                        Arrays.asList(new Object(), new Object()),
                        null,
                        null,
                        null,
                        null,
                        null);
        check(carousel.apply() == null && carousel.calls == 0 && count(BANNER) == 1, "banner");
        Call missing =
                new Call(banner, null, null, Collections.emptyList(), null, null, null, null, null);
        missing.fake = true;
        check(missing.apply() == null && missing.calls == 1 && count(BANNER) == 1, "empty banner");
    }

    static void put(Object row, String key, Object value) throws Exception {
        Field field = row.getClass().getDeclaredField(key);
        field.setAccessible(true);
        field.set(row, value);
    }

    static void kotlin(String page, String field, String getter, String model, int rule)
            throws Throwable {
        Object reply = construct(page), ad = construct(model), item = construct(model);
        if (rule == RELATED) {
            put(
                    ad,
                    "a",
                    type("com.bapis.bilibili.app.viewunite.common.KRelateCardType$CM")
                            .getField("INSTANCE")
                            .get(null));
        } else if (rule == DYNAMIC) {
            put(
                    ad,
                    "a",
                    type("com.bapis.bilibili.app.dynamic.v2.KDynamicType$AD")
                            .getField("INSTANCE")
                            .get(null));
        } else {
            Object cm = construct("com.bapis.bilibili.polymer.app.search.v1.u1");
            put(ad, "g", type(model + "$r").getConstructor(cm.getClass()).newInstance(cm));
        }
        put(reply, field, Arrays.asList(item, ad, item));
        long before = count(rule);
        List<?> out = (List<?>) run(reply, getter);
        check(out.size() == 2 && out.get(0) == item && out.get(1) == item, "kotlin " + page);
        check(count(rule) == before + 1, "kotlin count");
    }

    static void classic() throws Throwable {
        String peg = "com.bilibili.pegasus.";
        Object reply = construct(peg + "api.modelv2.PegasusHotFeedResponse");
        Object ad = construct(peg + "api.model.BasicIndexItem");
        Object video = construct(peg + "api.model.BasicIndexItem");
        put(ad, "isAd", true);
        put(video, "title", "广告与推广的历史");
        put(reply, "items", new ArrayList<>(Arrays.asList(video, ad)));
        Call page = new Call(lookup(peg + "hot.base.BaseHotFragment", "Cf"), null, reply);
        page.fake = true;
        long before = count(FEED);
        page.apply();
        List<?> rows = (List<?>) reply.getClass().getField("items").get(reply);
        check(rows.size() == 1 && rows.get(0) == video, "ordinary title retained");
        check(count(FEED) == before + 1, "popular counter");
    }

    interface Case {
        void run() throws Throwable;
    }

    static int errors;

    static void test(String what, Case body) {
        try {
            body.run();
            System.out.println("PASS " + what);
        } catch (Throwable t) {
            errors++;
            System.out.println("FAIL " + what);
            t.printStackTrace(System.out);
        }
    }

    public static void main(String[] args) throws Throwable {
        target = new PathClassLoader(args[0], ArtSmoke.class.getClassLoader());
        Hooks hooks =
                new Hooks(
                        target,
                        state,
                        (member, callback) -> {
                            if (registry.put(member, callback) != null)
                                throw new AssertionError("Duplicate hook");
                        },
                        System.out::println);
        String app = "tv.danmaku.bili.HiltApplication";
        hooks.install(app, new Targets(), true);
        check((state.installed & (1 << BANNER)) == 0, "no unverified banner hook");
        check(enabled(state.installed, SPLASH), "signature-only splash");
        System.out.println("Starting dex scan after " + registry.size() + " stable hooks");
        List<java.io.File> files = Collections.singletonList(new java.io.File(args[0]));
        check(Targets.isBaseline(files), "baseline fingerprint");
        Targets resolved = DexIndex.scan(files);
        check(
                resolved.toString().equals(Targets.baseline().toString()),
                "automatic lookup on baseline");
        hooks.install(app, resolved, false);
        int first = registry.size();
        hooks.install(app, resolved, false);
        check(first == 67 && registry.size() == first, "idempotent registration");
        System.out.println(
                "Installed "
                        + registry.size()
                        + " flags="
                        + state.installed
                        + " partial="
                        + state.partial);
        for (Executable e : registry.keySet())
            System.out.println("  " + e.getDeclaringClass().getName() + "#" + e.getName());
        String v = "com.bapis.bilibili.app.viewunite.",
                search = "com.bapis.bilibili.polymer.app.search.v1.";
        test("relates", () -> pb(v + "common.Relates", "Cards", RELATED, 1, 8, 5));
        test("pagination", () -> pb(v + "v1.RelatesFeedReply", "Relates", RELATED, 1, 50, 0));
        test("search", () -> pb(search + "SearchAllResponse", "Item", SEARCH, 4, 202, 1, 0));
        test(
                "search tab",
                () -> pb(search + "SearchByTypeResponse", "Items", SEARCH, 6, 202, 1, 0));
        test(
                "dynamic",
                () ->
                        pb(
                                "com.bapis.bilibili.app.dynamic.v2.DynamicList",
                                "List",
                                DYNAMIC,
                                1,
                                8,
                                15));
        test("home", ArtSmoke::home);
        test("hot pages", ArtSmoke::classic);
        test(
                "K relates",
                () ->
                        kotlin(
                                v + "common.KRelates",
                                "a",
                                "getCards",
                                v + "common.KRelateCard",
                                RELATED));
        test(
                "K pagination",
                () ->
                        kotlin(
                                v + "v1.KRelatesFeedReply",
                                "a",
                                "getRelates",
                                v + "common.KRelateCard",
                                RELATED));
        test(
                "K search",
                () -> kotlin(search + "KSearchAllResponse", "d", "getItem", search + "i0", SEARCH));
        test(
                "K search tab",
                () ->
                        kotlin(
                                search + "KSearchByTypeResponse",
                                "f",
                                "getItems",
                                search + "i0",
                                SEARCH));
        test(
                "K dynamic",
                () ->
                        kotlin(
                                "com.bapis.bilibili.app.dynamic.v2.KDynamicList",
                                "a",
                                "getList",
                                "com.bapis.bilibili.app.dynamic.v2.KDynamicItem",
                                DYNAMIC));
        test("route", ArtSmoke::routes);
        test("pause", ArtSmoke::pause);
        test("free data guide", ArtSmoke::traffic);
        test("splash + banner", ArtSmoke::display);
        test("game mentions", ArtSmoke::gameMentions);
        System.out.println("checks=" + passed + " errors=" + errors);
        if (errors != 0 || state.partial != 0 || state.installed != ALL) System.exit(1);
    }
}
