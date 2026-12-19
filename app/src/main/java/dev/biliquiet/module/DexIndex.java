package dev.biliquiet.module;

import static dev.biliquiet.module.Targets.Slot.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Reads standard APK dex tables on one worker. No class initialization or native code. Offsets and
 * index order follow https://source.android.com/docs/core/runtime/dex-format
 */
final class DexIndex {
    private static final String PAUSE = "Lkntr/app/ad/biz/videodetail/pausedpage/";
    private static final String ROUTE = "Lcom/bilibili/lib/brouter/api/internal/";
    private static final String SEARCH = "Lcom/bapis/bilibili/polymer/app/search/v1/";
    private static final String FEEDS = "Lcom/bilibili/pegasus/api/modelv2/";
    private final Targets found = new Targets();
    private final Map<String, String> wrappers = new HashMap<>();
    private int files;

    static Targets scan(List<File> apks) throws IOException {
        DexIndex index = new DexIndex();
        // Reuse storage across entries. The client currently has 39 compressed dex files.
        byte[] bytes = new byte[0];
        for (File file : apks) {
            try (ZipFile zip = new ZipFile(file)) {
                Enumeration<? extends ZipEntry> list = zip.entries();
                while (list.hasMoreElements()) {
                    ZipEntry e = list.nextElement();
                    String name = e.getName();
                    if (!name.endsWith(".dex") || !name.matches("classes[0-9]*\\.dex")) continue;
                    long size = e.getSize();
                    if (size < 112 || size > 48 * 1024 * 1024 || ++index.files > 256)
                        throw new IOException("Unsupported dex size or count");
                    if (bytes.length < size) bytes = new byte[(int) size];
                    try (DataInputStream stream = new DataInputStream(zip.getInputStream(e))) {
                        stream.readFully(bytes, 0, (int) size);
                    }
                    try {
                        index.visit(new Dex(bytes, (int) size));
                    } catch (IndexOutOfBoundsException | IllegalArgumentException malformed) {
                        throw new IOException("Invalid dex table", malformed);
                    }
                }
            }
        }
        if (index.files == 0) throw new IOException("No dex found");
        Targets t = index.found;
        for (String item : t.all(SEARCH_ITEM))
            for (String ad : t.all(SEARCH_AD))
                for (Map.Entry<String, String> entry : index.wrappers.entrySet())
                    if (entry.getKey().startsWith(item + "$") && ad.equals(entry.getValue()))
                        t.add(SEARCH_CM, entry.getKey());
        return t;
    }

    private void findGuide(Dex d, Targets.Slot slot) {
        String prefix = "L" + Targets.guidePrefix(slot).replace('.', '/');
        int lambda = d.typeId("Lkotlin/coroutines/jvm/internal/SuspendLambda;");
        if (lambda < 0) return;
        for (int id = d.lower(prefix); id < d.typeCount && d.isPrefix(id, prefix); id++) {
            int def = d.definition(id);
            if (def == 0 || d.i32(def + 8) != lambda || (d.i32(def + 4) & 0x600) != 0) continue;
            String name = d.javaName(id);
            if (Targets.isGuide(slot, name) && d.code(def, "invokeSuspend") != 0)
                found.add(slot, name);
        }
    }

    private void visit(Dex d) {
        findGuide(d, FREE_DATA);
        findGuide(d, FREE_DATA_V2);
        int upper =
                d.typeId(
                        "Lcom/bilibili/gripper/api/ad/biz/videodetail/underplayer/IAdUnderPlayer;");
        int paused =
                d.typeId(
                        "Lkntr/app/ad/base/protocol/biz/vd/pausedpage/IAdPausedPageRequestResult;");
        int data = d.typeId(PAUSE + "AdPausedPageData;");
        int uri = d.typeId("Lcom/bilibili/lib/brouter/uri/Uri;");
        int callback = d.typeId("Lcom/bilibili/okretro/BiliApiDataCallback;");
        int feed = d.typeId(FEEDS + "PegasusFeedResponse;");
        int hot = d.typeId(FEEDS + "PegasusHotFeedResponse;");
        int mode = d.typeId("Lcom/bilibili/pegasus/PegasusVideoMode;");
        int kntr = d.typeId("Lkntr/common/listcommon/pegasus/PegasusVideoMode;");
        int item = d.stringId("getCardItem"),
                json = d.stringId("getJsonStr"),
                value = d.stringId("getValue");
        boolean search = d.hasTypePrefix(SEARCH);
        if (upper < 0
                && paused < 0
                && data < 0
                && uri < 0
                && feed < 0
                && hot < 0
                && mode < 0
                && kntr < 0
                && !search) return;

        for (int c = d.classes; c < d.classEnd; c += 32) {
            int owner = d.i32(c);
            if ((d.i32(c + 4) & 0x600) != 0) continue; // Skip interfaces and abstract classes.
            int interfaces = d.i32(c + 12);
            if (upper >= 0 && d.contains(interfaces, upper)) found.add(UPPER, d.javaName(owner));
            if (paused >= 0 && d.contains(interfaces, paused) && d.isPrefix(owner, PAUSE))
                found.add(PAUSE_RESULT, d.javaName(owner));
            if (callback >= 0 && (feed >= 0 || hot >= 0) && d.i32(c + 8) == callback) {
                int code = d.code(c, "onDataSuccess");
                if (code == 0 || d.i32(code + 12) < 2) continue;
                // First instruction must cast the sole argument of the erased callback.
                int reg = d.u16(code) - 1;
                if (d.u16(code + 16) != ((reg << 8) | 0x1f)) continue;
                int cast = d.u16(code + 18);
                if (cast == feed) found.add(FEED, d.javaName(owner));
                if (cast == hot) found.add(HOT, d.javaName(owner));
            }
        }

        // method_ids may contain references defined in a different dex. Require a local definition.
        for (int m = d.methods; m < d.methodEnd; m += 8) {
            int proto = d.protos + 12 * d.u16(m + 2);
            int ret = d.i32(proto + 4), name = d.i32(m + 4), owner = d.u16(m);
            boolean query = search && (name == item || name == value || name == json);
            int args = d.i32(proto + 8);
            if (ret != mode && ret != kntr && ret != data && !query && !(uri >= 0 && ret == owner))
                continue;
            if (query && !d.isPrefix(owner, SEARCH)) continue;
            if (args != 0 && d.i32(args) != 1) continue;
            int def = d.definition(owner);
            if (def == 0
                    || (d.i32(def + 4) & 0x200) != 0
                    || (ret != owner && (d.i32(def + 4) & 0x400) != 0)) continue;
            if (args == 0) {
                if (ret == mode && d.equal(name, "getVideoMode"))
                    found.add(MODE, d.javaName(owner));
                if (ret == kntr && d.equal(name, "invoke")) found.add(KNTR_MODE, d.javaName(owner));
                if (!query) continue;
                if (name == item && d.isPrefix(ret, SEARCH))
                    found.add(SEARCH_ITEM, d.javaName(owner));
                if (name == value && d.isPrefix(ret, SEARCH))
                    wrappers.put(d.javaName(owner), d.javaName(ret));
                if (name == json && d.firstString(def, "toString", "KSearchAdCard(jsonStr="))
                    found.add(SEARCH_AD, d.javaName(owner));
            } else if (ret == data
                    && d.isPrefix(owner, PAUSE)
                    && d.descriptor(d.u16(args + 4)).equals("[B")) {
                found.add(PAUSE_CODEC, d.javaName(owner));
            } else if (ret == owner && d.u16(args + 4) == uri) {
                if (d.isPrefix(owner, ROUTE + "DefaultRouteRequest$"))
                    found.add(BUILDER, d.javaName(owner));
                if (d.isPrefix(owner, ROUTE + "AbstractRouteRequest$"))
                    found.add(PARENT, d.javaName(owner));
            }
        }
    }

    private static final class Dex {
        final byte[] bytes;
        final int limit,
                strings,
                stringCount,
                types,
                typeCount,
                protos,
                methods,
                methodEnd,
                classes,
                classEnd;
        final int[] definitions;

        Dex(byte[] data, int length) throws IOException {
            bytes = data;
            limit = length;
            String version = new String(bytes, 0, 8, StandardCharsets.US_ASCII);
            if (!version.matches("dex\\n0(35|37|38|39|40)\\x00")
                    || i32(32) != length
                    || i32(36) != 112
                    || i32(40) != 0x12345678) throw new IOException("Unsupported dex header");
            strings = table(56, 4);
            stringCount = i32(56);
            types = table(64, 4);
            typeCount = i32(64);
            if (typeCount > 65536) throw new IOException("Too many types");
            protos = table(72, 12);
            methods = table(88, 8);
            methodEnd = methods + 8 * i32(88);
            classes = table(96, 32);
            classEnd = classes + 32 * i32(96);
            definitions = new int[typeCount];
            for (int c = classes; c < classEnd; c += 32) definitions[i32(c)] = c;
        }

        int definition(int id) {
            return definitions[id];
        }

        int table(int at, int width) {
            int size = i32(at), offset = i32(at + 4);
            if (size < 0 || offset < 0 || offset + (long) width * size > limit)
                throw new IllegalArgumentException();
            return offset;
        }

        int u16(int p) {
            if (p < 0 || p > limit - 2) throw new IndexOutOfBoundsException();
            return (bytes[p] & 255) | ((bytes[p + 1] & 255) << 8);
        }

        int i32(int p) {
            return u16(p) | (u16(p + 2) << 16);
        }

        // All search keys are ASCII. Compare in place instead of copying every string in the APK.
        int start(int id) {
            if (id < 0 || id >= stringCount) throw new IllegalArgumentException();
            int p = i32(strings + 4 * id);
            for (int i = 0; i < 5 && p < limit; i++) if (bytes[p++] >= 0) return p;
            throw new IllegalArgumentException();
        }

        int compare(int id, String key, boolean prefix) {
            int at = start(id);
            for (int i = 0; i < key.length(); i++) {
                if (at >= limit) throw new IllegalArgumentException();
                int delta = (bytes[at++] & 255) - key.charAt(i);
                if (delta != 0) return delta;
            }
            if (at >= limit) throw new IllegalArgumentException();
            return prefix ? 0 : bytes[at] & 255;
        }

        boolean equal(int id, String key) {
            return compare(id, key, false) == 0;
        }

        int stringId(String key) {
            int lo = 0, hi = stringCount;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (compare(mid, key, false) < 0) lo = mid + 1;
                else hi = mid;
            }
            return lo < stringCount && equal(lo, key) ? lo : -1;
        }

        int typeName(int id) {
            if (id < 0 || id >= typeCount) throw new IllegalArgumentException();
            return i32(types + 4 * id);
        }

        int lower(String key) {
            int lo = 0, hi = typeCount;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (compare(typeName(mid), key, false) < 0) lo = mid + 1;
                else hi = mid;
            }
            return lo;
        }

        int typeId(String name) {
            int id = lower(name);
            return id < typeCount && equal(typeName(id), name) ? id : -1;
        }

        boolean hasTypePrefix(String prefix) {
            int id = lower(prefix);
            return id < typeCount && isPrefix(id, prefix);
        }

        boolean isPrefix(int id, String prefix) {
            return compare(typeName(id), prefix, true) == 0;
        }

        String descriptor(int id) {
            int start = start(typeName(id)), end = start;
            while (end < limit && end - start < 1024 && bytes[end] != 0) end++;
            if (end >= limit || bytes[end] != 0) throw new IllegalArgumentException();
            return new String(bytes, start, end - start, StandardCharsets.UTF_8);
        }

        String javaName(int id) {
            String s = descriptor(id);
            if (s.length() < 3 || !s.startsWith("L") || !s.endsWith(";"))
                throw new IllegalArgumentException();
            return s.substring(1, s.length() - 1).replace('/', '.');
        }

        boolean contains(int list, int type) {
            if (list == 0) return false;
            int count = i32(list);
            if (count < 0 || count > typeCount) throw new IllegalArgumentException();
            for (int i = 0; i < count; i++) if (u16(list + 4 + i * 2) == type) return true;
            return false;
        }

        private int cursor;

        int uleb() {
            int n = 0;
            for (int shift = 0; shift <= 28 && cursor < limit; shift += 7) {
                int b = bytes[cursor++] & 255;
                n |= (b & 127) << shift;
                if (b < 128) return n;
            }
            throw new IllegalArgumentException();
        }

        int code(int def, String wanted) {
            cursor = i32(def + 24);
            if (cursor == 0) return 0;
            int fields = uleb() + uleb(), direct = uleb(), virtual = uleb();
            if (fields < 0
                    || fields > 65536
                    || direct < 0
                    || direct > 65536
                    || virtual < 0
                    || virtual > 65536) throw new IllegalArgumentException();
            for (int i = 0; i < fields; i++) {
                uleb();
                uleb();
            }
            int index = 0;
            for (int i = 0; i < direct + virtual; i++) {
                if (i == direct) index = 0;
                index += uleb();
                uleb();
                int code = uleb();
                if (index < 0 || index >= (methodEnd - methods) / 8)
                    throw new IllegalArgumentException();
                if (equal(i32(methods + 8 * index + 4), wanted)) return code;
            }
            return 0;
        }

        boolean firstString(int def, String method, String text) {
            int start = code(def, method);
            if (start == 0 || i32(start + 12) < 3) return false;
            int opcode = u16(start + 16) & 255;
            if (opcode == 0x1a) return equal(u16(start + 18), text);
            return opcode == 0x1b && equal(i32(start + 18), text);
        }
    }
}
