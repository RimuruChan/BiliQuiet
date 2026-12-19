package dev.biliquiet.module;

import static dev.biliquiet.module.Rules.*;
import static dev.biliquiet.module.Targets.Slot;

import android.app.Application;

import io.github.libxposed.api.XposedInterface.Hooker;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Resolve concrete, typed members against the running client before hooking. */
final class Hooks {
    interface Bridge {
        void hook(Executable member, Hooker callback) throws Throwable;
    }

    private interface Step {
        void install() throws Throwable;
    }

    private static final String PEG = "com.bilibili.pegasus.";
    private static final String VIEW = "com.bapis.bilibili.app.viewunite.";
    private static final String QUERY = "com.bapis.bilibili.polymer.app.search.v1.";
    private static final String DYN = "com.bapis.bilibili.app.dynamic.v2.";
    private static final String PAUSED = "kntr.app.ad.biz.videodetail.pausedpage.";
    private static final String RESULT =
            "kntr.app.ad.base.protocol.biz.vd.pausedpage.IAdPausedPageRequestResult$ResultType";
    private static final String UPPER = "com.bilibili.gripper.api.ad.biz.videodetail.underplayer.";
    private static final String URI = "com.bilibili.lib.brouter.uri.Uri";
    private Targets targets;
    private boolean warmingUp;
    private final Set<Executable> registered = new HashSet<>();
    private final ClassLoader loader;
    private final Reporter report;
    private final Bridge bridge;
    private final Consumer<String> log;

    Hooks(ClassLoader loader, Reporter report, Bridge bridge, Consumer<String> log) {
        this.loader = loader;
        this.report = report;
        this.bridge =
                (member, callback) -> {
                    if (registered.contains(member)) return;
                    bridge.hook(member, callback);
                    registered.add(member);
                };
        this.log = log;
    }

    private Class<?> cls(String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    private Class<?>[] types(String... names) throws ClassNotFoundException {
        Class<?>[] types = new Class<?>[names.length];
        for (int i = 0; i < names.length; i++) {
            switch (names[i]) {
                case "boolean":
                    types[i] = boolean.class;
                    break;
                case "int":
                    types[i] = int.class;
                    break;
                default:
                    types[i] = cls(names[i]);
            }
        }
        return types;
    }

    private Method fn(String owner, String name, String result, String... params)
            throws ReflectiveOperationException {
        Method m = cls(owner).getDeclaredMethod(name, types(params));
        if (!m.getReturnType().getName().equals(result))
            throw new NoSuchMethodException(owner + "." + name + " -> " + result);
        m.setAccessible(true);
        return m;
    }

    // Match obfuscated methods by shape only on narrowly identified owner classes.
    private List<Method> signature(
            String owner, boolean staticMethod, String result, String... params)
            throws ReflectiveOperationException {
        Class<?>[] args = types(params);
        List<Method> found = new ArrayList<>();
        for (Method m : cls(owner).getDeclaredMethods()) {
            if (m.isBridge()
                    || m.isSynthetic()
                    || Modifier.isAbstract(m.getModifiers())
                    || Modifier.isStatic(m.getModifiers()) != staticMethod
                    || !m.getReturnType().getName().equals(result)
                    || !Arrays.equals(m.getParameterTypes(), args)) continue;
            m.setAccessible(true);
            found.add(m);
        }
        return found;
    }

    private Method unique(String owner, boolean stat, String result, String... params)
            throws ReflectiveOperationException {
        List<Method> candidates = signature(owner, stat, result, params);
        if (candidates.size() != 1)
            throw new NoSuchMethodException(owner + " matched " + candidates.size());
        return candidates.get(0);
    }

    private void each(int rule, Slot slot, OwnerStep step) {
        List<String> owners = targets.all(slot);
        if (owners.isEmpty()) {
            report.partial |= 1 << rule;
            if (!warmingUp) log.accept(slot + " has no verified candidates");
        }
        for (String owner : owners) tryRule(rule, slot + " " + owner, () -> step.install(owner));
    }

    private interface OwnerStep {
        void install(String owner) throws Throwable;
    }

    private void tryRule(int rule, String label, Step action) {
        try {
            action.install();
            if (rule >= 0) report.installed |= 1 << rule;
        } catch (Throwable ex) {
            if (rule >= 0) report.partial |= 1 << rule;
            if (!warmingUp) log.accept(label + " skipped: " + ex);
        }
    }

    synchronized void install(String application, Targets resolved, boolean warmingUp) {
        this.targets = resolved;
        this.warmingUp = warmingUp;
        report.installed = report.partial = 0;
        tryRule(
                -1,
                "stats",
                () -> {
                    Method create = cls(application).getMethod("onCreate");
                    bridge.hook(
                            create,
                            chain -> {
                                Object app = chain.getThisObject();
                                if (app instanceof Application
                                        && HOST.equals(((Application) app).getPackageName()))
                                    report.attach((Application) app);
                                return chain.proceed();
                            });
                });
        // Cold starts choose between local, realtime and deep-link orders. Only count
        // the final winner. A separate hot-start gate runs before HotSplashActivity.
        tryRule(
                SPLASH,
                "final cold splash",
                () -> {
                    Method choose =
                            unique(
                                    "tv.danmaku.bili.MainActivitySplashComponentExtKt",
                                    true,
                                    "tv.danmaku.bili.splash.ad.model.SplashOrder",
                                    "tv.danmaku.bili.MainActivityV2");
                    bridge.hook(
                            choose,
                            chain -> {
                                Object order = chain.proceed();
                                if (order == null || !report.enabled(SPLASH)) return order;
                                report.hit(SPLASH, order);
                                return null;
                            });
                });
        boolean coldHook = enabled(report.installed, SPLASH);
        tryRule(
                SPLASH,
                "hot splash",
                () -> {
                    String model = "tv.danmaku.bili.splash.ad.model.";
                    Method select =
                            unique(
                                    "tv.danmaku.bili.splash.ad.core.SplashManager",
                                    true,
                                    model + "SplashOrder",
                                    "boolean",
                                    model + "SplashSource");
                    bridge.hook(
                            select,
                            chain -> {
                                Object order = chain.proceed();
                                Object source = chain.getArg(1);
                                if (coldHook
                                        && source instanceof Enum
                                        && !"HOT".equals(((Enum<?>) source).name())) return order;
                                if (order == null || !report.enabled(SPLASH)) return order;
                                report.hit(SPLASH, order);
                                return null;
                            });
                });
        tryRule(PAUSE, "pause result", this::pauseResult);
        tryRule(PAUSE, "pause end-page", this::pauseDecoded);
        tryRule(TRAFFIC, "free data guide", () -> freeDataGuide(Slot.FREE_DATA));
        tryRule(TRAFFIC, "free data guide v2", () -> freeDataGuide(Slot.FREE_DATA_V2));
        tryRule(FEED, "home", this::home);
        each(FEED, Slot.FEED, owner -> classic(false, owner));
        each(FEED, Slot.HOT, owner -> classic(true, owner));
        tryRule(FEED, "popular", () -> classic(true, null));
        for (String name : new String[] {"getUpperAdView", "getUpperNestView", "getUpperHDView"})
            tryRule(BANNER, name, () -> banner(name));
        tryRule(
                PANEL,
                "CM half panel",
                () -> {
                    Method panel =
                            unique(
                                    upper(),
                                    false,
                                    "void",
                                    "android.content.Context",
                                    "com.bilibili.gripper.api.ad.biz.videodetail.panel.VideoDetailPanelRequest");
                    bridge.hook(
                            panel,
                            chain -> {
                                if (!report.enabled(PANEL) || chain.getArg(1) == null)
                                    return chain.proceed();
                                report.hit(PANEL, chain.getArg(1));
                                return null;
                            });
                });
        for (boolean kotlin : new boolean[] {false, true}) {
            String k = kotlin ? "K" : "";
            list(RELATED, VIEW + "common." + k + "Relates", "Cards", kotlin);
            list(RELATED, VIEW + "v1." + k + "RelatesFeedReply", "Relates", kotlin);
            list(SEARCH, QUERY + k + "SearchAllResponse", "Item", kotlin);
            list(SEARCH, QUERY + k + "SearchByTypeResponse", "Items", kotlin);
            list(DYNAMIC, DYN + k + "DynamicList", "List", kotlin);
            list(MENTIONS, VIEW + "common." + k + "VideoMentions", "Mentions", kotlin);
        }
        tryRule(MENTIONS, "video mention section", this::mentionSection);
        story();
    }

    private void freeDataGuide(Slot slot) throws Throwable {
        String owner = targets.one(slot);
        if (!Targets.isGuide(slot, owner)) throw new ClassNotFoundException(owner);
        Class<?> type = cls(owner);
        Field label = type.getDeclaredField("label");
        Field toast = type.getDeclaredField("$toast");
        Method show = fn(owner, "invokeSuspend", "java.lang.Object", "java.lang.Object");
        if (type.getSuperclass() != cls("kotlin.coroutines.jvm.internal.SuspendLambda")
                || label.getType() != int.class
                || toast.getType().isPrimitive()
                || Modifier.isStatic(label.getModifiers())
                || Modifier.isStatic(toast.getModifiers())
                || Modifier.isStatic(show.getModifiers())) throw new NoSuchMethodException(owner);
        label.setAccessible(true);
        Object unit = cls("kotlin.Unit").getField("INSTANCE").get(null);
        bridge.hook(
                show,
                chain -> {
                    Object job = chain.getThisObject();
                    // Only skip a new display. Let an already visible toast finish or cancel.
                    if (!report.enabled(TRAFFIC) || chain.getArg(0) != unit || label.getInt(job) != 0)
                        return chain.proceed();
                    report.hit(TRAFFIC, job);
                    return unit;
                });
    }

    private void pauseResult() throws Throwable {
        Class<?> resultType = cls(RESULT);
        Field noAd = resultType.getField("NO_AD");
        Field ad = resultType.getField("AD");
        Class<?> impl = cls(targets.one(Slot.PAUSE_RESULT));
        if (!cls(RESULT.substring(0, RESULT.indexOf('$'))).isAssignableFrom(impl))
            throw new ClassNotFoundException("Pause result type");
        Constructor<?> ctor =
                impl.getDeclaredConstructor(
                        cls(PAUSED + "AdPausedPageData"),
                        resultType,
                        String.class,
                        String.class,
                        String.class,
                        String.class);
        bridge.hook(
                ctor,
                chain -> {
                    Object data = chain.getArg(0);
                    if (!report.enabled(PAUSE) || data == null || chain.getArg(1) != ad.get(null))
                        return chain.proceed();
                    Object[] a = chain.getArgs().toArray();
                    a[0] = null;
                    a[1] = noAd.get(null);
                    Object result = chain.proceed(a);
                    report.hit(PAUSE, data);
                    return result;
                });
    }

    private void pauseDecoded() throws Throwable {
        String wrapper = "kntr.common.ad.source.KSourceContentWrapper";
        Method decode =
                unique(targets.one(Slot.PAUSE_CODEC), true, PAUSED + "AdPausedPageData", "[B");
        Method source = fn(PAUSED + "AdPausedPageData", "getAd", wrapper);
        Method filled = fn(wrapper, "getHasAdContent", "boolean");
        bridge.hook(
                decode,
                chain -> {
                    Object data = chain.proceed();
                    if (data == null || !report.enabled(PAUSE)) return data;
                    Object ad = source.invoke(data);
                    if (ad == null || !Boolean.TRUE.equals(filled.invoke(ad))) return data;
                    report.hit(PAUSE, chain.getArg(0));
                    return null;
                });
    }

    private String upper() throws ReflectiveOperationException {
        String owner = targets.one(Slot.UPPER);
        if (!cls(UPPER + "IAdUnderPlayer").isAssignableFrom(cls(owner)))
            throw new ClassNotFoundException("Under-player ad interface");
        return owner;
    }

    private void banner(String name) throws Throwable {
        String callback = UPPER + "IAdUnderPlayerCallback";
        String data = "com.bilibili.adcommon.data.model.";
        boolean carousel = name.equals("getUpperAdView");
        Method m =
                carousel
                        ? unique(
                                upper(),
                                false,
                                callback,
                                "android.view.ViewGroup",
                                "java.util.List",
                                UPPER + "AdUpperBridge",
                                UPPER + "AdUpperConfig",
                                "java.util.List",
                                "java.util.List",
                                data + "AdUpperExtraDataDto")
                        : unique(
                                upper(),
                                false,
                                callback,
                                "android.view.ViewGroup",
                                data
                                        + (name.equals("getUpperHDView")
                                                ? "AdRelateItem"
                                                : "AdUnderPlayer"),
                                UPPER + "AdUpperBridge",
                                UPPER + "AdUpperConfig");
        bridge.hook(
                m,
                chain -> {
                    if (!report.enabled(BANNER)) return chain.proceed();
                    Object input = chain.getArg(1);
                    if (carousel) {
                        List<?> preferred = (List<?>) chain.getArg(4);
                        if (preferred != null && !preferred.isEmpty()) input = preferred;
                        if (input == null || ((List<?>) input).isEmpty()) return chain.proceed();
                        // An ad carousel is one slot, even when several creatives rotate in it.
                        Object first = null;
                        for (Object x : (List<?>) input)
                            if (x != null) {
                                first = x;
                                break;
                            }
                        input = first;
                    }
                    if (input == null) return chain.proceed();
                    report.hit(BANNER, input);
                    return null;
                });
    }

    private interface Check {
        boolean ad(Object item) throws Throwable;

        default void record(Reporter rep, int rule, Object item) {
            rep.hit(rule, item);
        }
    }

    private List<?> clean(List<?> original, int rule, Check check) {
        if (!report.enabled(rule) || original == null || original.isEmpty()) return original;
        List<Object> removed = new ArrayList<>();
        Predicate<Object> test =
                item -> {
                    try {
                        if (!check.ad(item)) return false;
                        removed.add(item);
                        return true;
                    } catch (Throwable ignored) {
                        return false;
                    }
                };
        List<?> result = Rules.filter(original, test);
        for (Object item : removed) check.record(report, rule, item);
        return result;
    }

    private void home() throws Throwable {
        String base = PEG + "data.base.BasePegasusData",
                adInfo = "com.bilibili.adcommon.data.AdInfo";
        Class<?> holder = cls(PEG + "PegasusHolderData"), model = cls(base);
        Method biz = fn(PEG + "PegasusHolderData", "getBizType", PEG + "BizType");
        Method info = fn(base, "getAdInfo", adInfo);
        Method isAd = fn(adInfo, "isAd", "boolean");
        Method nature = fn(adInfo, "getNatureAd", "int");
        Method go = fn(base, "getCardGoto", "java.lang.String");
        Method type = fn(base, "getCardType", "java.lang.String");
        Check ad =
                item -> {
                    if (!holder.isInstance(item)) return false;
                    Object kind = biz.invoke(item);
                    if (kind instanceof Enum && ((Enum<?>) kind).name().equals("AD")) return true;
                    if (!model.isInstance(item)) return false;
                    Object metadata = info.invoke(item);
                    return (metadata != null
                                    && (Boolean.TRUE.equals(isAd.invoke(metadata))
                                            || (int) nature.invoke(metadata) == 1))
                            || promo((String) go.invoke(item))
                            || promo((String) type.invoke(item));
                };
        Method items = fn(PEG + "data.base.PegasusResponse", "getItems", "java.util.List");
        bridge.hook(items, chain -> clean((List<?>) chain.proceed(), FEED, ad));
    }

    private void classic(boolean hot, String owner) throws Throwable {
        Class<?> base = cls(PEG + "api.model.BasicIndexItem");
        Field ad = base.getField("isAd"),
                type = base.getField("cardType"),
                go = base.getField("cardGoto");
        Method card = base.getMethod("isAdCard");
        Method nature = base.getMethod("isNatualAdCard");
        Check check =
                item ->
                        base.isInstance(item)
                                && (ad.getBoolean(item)
                                        || promo((String) type.get(item))
                                        || promo((String) go.get(item))
                                        || Boolean.TRUE.equals(nature.invoke(item))
                                        || Boolean.TRUE.equals(card.invoke(item)));
        String name =
                PEG + "api.modelv2." + (hot ? "PegasusHotFeedResponse" : "PegasusFeedResponse");
        Class<?> result = cls(name);
        Field list = result.getField("items");
        Hooker callback =
                chain -> {
                    Object data = chain.getArg(0);
                    if (report.enabled(FEED) && result.isInstance(data)) {
                        List<?> old = (List<?>) list.get(data);
                        List<?> out = clean(old, FEED, check);
                        if (out != old) list.set(data, out);
                    }
                    return chain.proceed();
                };
        if (owner == null) {
            List<Method> pages = signature(PEG + "hot.base.BaseHotFragment", false, "void", name);
            if (pages.isEmpty() || pages.size() > 2) throw new NoSuchMethodException("Hot pages");
            for (Method page : pages) bridge.hook(page, callback);
        } else {
            if (!cls("com.bilibili.okretro.BiliApiDataCallback").isAssignableFrom(cls(owner)))
                throw new ClassNotFoundException("Feed callback");
            bridge.hook(fn(owner, "onDataSuccess", "void", "java.lang.Object"), callback);
        }
    }

    // Bind each matcher once. Filter by typed commercial fields, never visible title/author text.
    private Check mentions(boolean kotlin) throws ReflectiveOperationException {
        String base = VIEW + "common." + (kotlin ? "K" : "");
        String item = base + "Mention", kind = base + "MentionType";
        Method type = fn(item, "getMType", kind);
        Method cards = fn(item, kotlin ? "getCards" : "getCardsList", "java.util.List");
        Method commercial = fn(item, "getCm", base + "MentionCM");
        Method map = fn(base + "MentionCM", kotlin ? "getCm" : "getCmMap", "java.util.Map");
        Class<?> game = kotlin ? cls(kind + "$MENTION_TYPE_GAME") : null;
        Method isGame = kotlin ? null : fn(base + "MentionCard", "hasGame", "boolean");
        return new Check() {
            @Override
            public boolean ad(Object group) throws Throwable {
                Object value = type.invoke(group);
                boolean games =
                        kotlin
                                ? game.isInstance(value)
                                : value instanceof Enum
                                        && "MENTION_TYPE_GAME".equals(((Enum<?>) value).name());
                if (games) return true;
                Object cm = commercial.invoke(group);
                if (cm != null && !((java.util.Map<?, ?>) map.invoke(cm)).isEmpty()) return true;
                // Older responses can omit the group type. Require every card to be a game.
                if (isGame == null) return false;
                List<?> items = (List<?>) cards.invoke(group);
                if (items == null || items.isEmpty()) return false;
                for (Object card : items)
                    if (!Boolean.TRUE.equals(isGame.invoke(card))) return false;
                return true;
            }

            @Override
            public void record(Reporter rep, int rule, Object group) {
                try {
                    List<?> items = (List<?>) cards.invoke(group);
                    if (items != null && !items.isEmpty()) {
                        for (Object card : items) if (card != null) rep.hit(rule, card);
                        return;
                    }
                } catch (ReflectiveOperationException ignored) {
                }
                rep.hit(rule, group);
            }
        };
    }

    // Both the original detail response and the asynchronous related page check this gate.
    // Skip the header only if filtering removed the last group.
    private void mentionSection() throws Throwable {
        String common = VIEW + "common.";
        Check predicate = mentions(false);
        Method has = fn(common + "Module", "hasVideoMentions", "boolean");
        Method get = fn(common + "Module", "getVideoMentions", common + "VideoMentions");
        Field backing = cls(common + "VideoMentions").getDeclaredField("mentions_");
        backing.setAccessible(true);
        bridge.hook(
                has,
                chain -> {
                    Object present = chain.proceed();
                    if (!Boolean.TRUE.equals(present) || !report.enabled(MENTIONS)) return present;
                    Object section = get.invoke(chain.getThisObject());
                    List<?> groups = (List<?>) backing.get(section);
                    if (groups == null || groups.isEmpty()) return present;
                    return !clean(groups, MENTIONS, predicate).isEmpty();
                });
    }

    private Check matcher(int rule, boolean k) throws ReflectiveOperationException {
        if (rule == MENTIONS) return mentions(k);
        if (rule == RELATED && !k) {
            String item = VIEW + "common.RelateCard";
            Method cm = fn(item, "hasCm", "boolean"),
                    kind = fn(item, "getRelateCardTypeValue", "int");
            return row -> (boolean) cm.invoke(row) || (int) kind.invoke(row) == 5;
        }
        if (rule == RELATED) {
            String type = VIEW + "common.KRelateCardType";
            Method kind = fn(VIEW + "common.KRelateCard", "getRelateCardType", type);
            Class<?> ad = cls(type + "$CM");
            return row -> ad.isInstance(kind.invoke(row));
        }
        if (rule == SEARCH && !k) {
            Method cm = fn(QUERY + "Item", "hasCm", "boolean");
            return row -> (boolean) cm.invoke(row);
        }
        if (rule == SEARCH) {
            String item = targets.one(Slot.SEARCH_ITEM), wrapper = targets.one(Slot.SEARCH_CM);
            String data = targets.one(Slot.SEARCH_AD);
            Method kind = cls(item).getDeclaredMethod("getCardItem");
            Class<?> ad = cls(wrapper);
            if (!item.startsWith(QUERY)
                    || !wrapper.startsWith(item + "$")
                    || !kind.getReturnType().isInterface()
                    || !kind.getReturnType().isAssignableFrom(ad))
                throw new ClassNotFoundException("Search card wrapper");
            kind.setAccessible(true);
            fn(wrapper, "getValue", data);
            fn(data, "getJsonStr", "java.lang.String");
            return row -> ad.isInstance(kind.invoke(row));
        }
        if (!k) {
            Method kind = fn(DYN + "DynamicItem", "getCardTypeValue", "int");
            return row -> (int) kind.invoke(row) == 15;
        }
        Method kind = fn(DYN + "KDynamicItem", "getCardType", DYN + "KDynamicType");
        Class<?> ad = cls(DYN + "KDynamicType$AD");
        return row -> ad.isInstance(kind.invoke(row));
    }

    private void list(int rule, String owner, String prop, boolean kotlin) {
        tryRule(
                rule,
                owner,
                () -> {
                    Check check = matcher(rule, kotlin);
                    String getter = "get" + prop;
                    Method list = fn(owner, getter + (kotlin ? "" : "List"), "java.util.List");
                    bridge.hook(
                            list,
                            chain -> {
                                List<?> items = (List<?>) chain.proceed();
                                List<?> out = clean(items, rule, check);
                                return out == items || kotlin
                                        ? out
                                        : Collections.unmodifiableList(out);
                            });
                    if (kotlin) return;
                    // Protobuf lite offers indexed, count and OrBuilder access to the same field.
                    // Read the identical filtered snapshot for each, including paginated responses.
                    Field backing =
                            cls(owner)
                                    .getDeclaredField(
                                            Character.toLowerCase(prop.charAt(0))
                                                    + prop.substring(1)
                                                    + "_");
                    backing.setAccessible(true);
                    for (String suffix : new String[] {"Count", "", "OrBuilder", "OrBuilderList"}) {
                        boolean indexed = suffix.isEmpty() || suffix.equals("OrBuilder");
                        Method alt =
                                cls(owner)
                                        .getDeclaredMethod(
                                                getter + suffix,
                                                indexed
                                                        ? new Class<?>[] {int.class}
                                                        : new Class<?>[0]);
                        bridge.hook(
                                alt,
                                chain -> {
                                    if (!report.enabled(rule)) return chain.proceed();
                                    List<?> items = (List<?>) backing.get(chain.getThisObject());
                                    List<?> out = clean(items, rule, check);
                                    if (out == items) return chain.proceed();
                                    if (indexed) return out.get((Integer) chain.getArg(0));
                                    if (suffix.equals("Count")) return out.size();
                                    return Collections.unmodifiableList(out);
                                });
                    }
                });
    }

    private void story() {
        tryRule(
                STORY,
                "route builder",
                () -> {
                    String child = targets.one(Slot.BUILDER);
                    if (!child.startsWith(
                            "com.bilibili.lib.brouter.api.internal.DefaultRouteRequest$"))
                        throw new ClassNotFoundException("Builder package");
                    route(cls(child).getDeclaredConstructor(cls(URI)));
                });
        for (Slot slot : new Slot[] {Slot.PARENT, Slot.BUILDER}) {
            tryRule(
                    STORY,
                    "route " + slot,
                    () -> {
                        String owner = targets.one(slot);
                        if (cls(targets.one(Slot.BUILDER)).getSuperclass()
                                != cls(targets.one(Slot.PARENT)))
                            throw new ClassNotFoundException("Builder hierarchy");
                        route(unique(owner, false, owner, URI));
                    });
        }
        tryRule(
                STORY,
                "KNTR find",
                () ->
                        route(
                                fn(
                                        "kntr.base.router.Router",
                                        "find",
                                        "kntr.base.router.target.RouterTarget",
                                        URI)));
        tryRule(
                STORY,
                "KNTR launch",
                () ->
                        route(
                                fn(
                                        "kntr.base.router.Router",
                                        "launch",
                                        "kntr.base.router.Response",
                                        URI)));
        for (String name :
                new String[] {"getPlayStory", "getArcPlayStory", "getArcLandscapeStory"}) {
            tryRule(
                    STORY,
                    name,
                    () -> {
                        Method get = fn(VIEW + "v1.StoryEntrance", name, "boolean");
                        bridge.hook(get, chain -> report.enabled(STORY) ? false : chain.proceed());
                    });
        }
        each(STORY, Slot.MODE, owner -> videoMode(owner, false));
        each(STORY, Slot.KNTR_MODE, owner -> videoMode(owner, true));
    }

    private void videoMode(String owner, boolean kntr) throws Throwable {
        String type = (kntr ? "kntr.common.listcommon.pegasus." : PEG) + "PegasusVideoMode";
        Method get = fn(owner, kntr ? "invoke" : "getVideoMode", type);
        if (Modifier.isStatic(get.getModifiers()) || Modifier.isAbstract(get.getModifiers()))
            throw new NoSuchMethodException("Video mode provider");
        if (!kntr) fn(owner, "setVideoMode", "void", type);
        Field normal = cls(type).getField("MODE_USER_AUTO");
        bridge.hook(
                get,
                chain -> {
                    Object value = chain.proceed();
                    if (report.enabled(STORY)
                            && value instanceof Enum
                            && ((Enum<?>) value).name().endsWith("_STORY")) return normal.get(null);
                    return value;
                });
    }

    private void route(Executable target) throws Throwable {
        Field companion = cls(URI).getField("Companion");
        Method parse = fn(URI + "$Companion", "parse", URI, "java.lang.String");
        bridge.hook(
                target,
                chain -> {
                    Object input = chain.getArg(0);
                    if (!report.enabled(STORY) || input == null) return chain.proceed();
                    String old = input.toString();
                    String next = Routes.ordinary(old);
                    if (old.equals(next)) return chain.proceed();
                    Object uri = parse.invoke(companion.get(null), next);
                    return uri == null ? chain.proceed() : chain.proceed(new Object[] {uri});
                });
    }
}
