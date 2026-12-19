package dev.biliquiet.module;

import java.io.*;
import java.util.*;

/** Only class names are cached. Hooks revalidate each member on the current class loader. */
final class Targets {
    enum Slot {
        UPPER,
        PAUSE_RESULT,
        PAUSE_CODEC,
        BUILDER,
        PARENT,
        MODE,
        KNTR_MODE,
        FEED,
        HOT,
        SEARCH_ITEM,
        SEARCH_CM,
        SEARCH_AD,
        FREE_DATA,
        FREE_DATA_V2
    }

    private final EnumMap<Slot, Set<String>> names = new EnumMap<>(Slot.class);
    private static final int SCHEMA = 2;
    private static final int MAX_PER_SLOT = 12;
    private static final String CACHE_NAME = "biliquiet-targets.bin";

    void add(Slot slot, String name) {
        Set<String> set = names.computeIfAbsent(slot, key -> new TreeSet<>());
        if (set.size() <= MAX_PER_SLOT) set.add(name);
    }

    List<String> all(Slot slot) {
        Set<String> set = names.get(slot);
        if (set == null || set.size() > MAX_PER_SLOT) return Collections.emptyList();
        return new ArrayList<>(set);
    }

    String one(Slot slot) throws ClassNotFoundException {
        List<String> candidates = all(slot);
        if (candidates.size() != 1)
            throw new ClassNotFoundException(slot + " matched " + candidates.size());
        return candidates.get(0);
    }

    @Override
    public String toString() {
        return names.toString();
    }

    // Used while scanning the known client. Other builds start with stable symbols only.
    static boolean isBaseline(List<File> apks) {
        if (apks.size() != 1 || apks.get(0).length() != 256265234L) return false;
        // Check the central directory without inflating the dex files.
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(apks.get(0))) {
            java.util.zip.ZipEntry first = zip.getEntry("classes.dex");
            java.util.zip.ZipEntry last = zip.getEntry("classes39.dex");
            return first != null
                    && last != null
                    && first.getCrc() == 0xfd06383bL
                    && last.getCrc() == 0x5cdf673bL;
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }

    static String guidePrefix(Slot slot) {
        String player = slot == Slot.FREE_DATA ? "theseus" : "theseus2";
        return "com.bilibili.ship." + player + ".united.player.mediaplay.network."
                + "NetworkShowToastService$showFreeDataGuideToast$";
    }

    static boolean isGuide(Slot slot, String name) {
        // Only the outer display lambda. Ignore its nested click handlers and child jobs.
        String prefix = guidePrefix(slot);
        return name.startsWith(prefix) && name.substring(prefix.length()).matches("[0-9]+");
    }

    static Targets baseline() {
        Targets t = new Targets();
        t.add(Slot.UPPER, "alw0$e");
        String pause = "kntr.app.ad.biz.videodetail.pausedpage.";
        t.add(Slot.PAUSE_RESULT, pause + "b$b");
        t.add(Slot.PAUSE_CODEC, pause + "b");
        String route = "com.bilibili.lib.brouter.api.internal.";
        t.add(Slot.BUILDER, route + "DefaultRouteRequest$a");
        t.add(Slot.PARENT, route + "AbstractRouteRequest$a");
        for (String name : new String[] {"qc02", "sc02", "ty92"}) t.add(Slot.MODE, name);
        for (String name : new String[] {"qc8", "jsr0"}) t.add(Slot.KNTR_MODE, name);
        t.add(Slot.FEED, "cpe0$a");
        t.add(Slot.HOT, "rhr0");
        t.add(Slot.HOT, "com.bilibili.pegasus.hot.tab.IndexHotFragment$a");
        String search = "com.bapis.bilibili.polymer.app.search.v1.";
        t.add(Slot.SEARCH_ITEM, search + "i0");
        t.add(Slot.SEARCH_CM, search + "i0$r");
        t.add(Slot.SEARCH_AD, search + "u1");
        t.add(Slot.FREE_DATA, guidePrefix(Slot.FREE_DATA) + "4");
        t.add(Slot.FREE_DATA_V2, guidePrefix(Slot.FREE_DATA_V2) + "2");
        return t;
    }

    /** A reinstall, replacement of any split, or explicit refresh invalidates the result. */
    static String key(List<File> files, long generation) {
        StringBuilder s = new StringBuilder().append(SCHEMA).append('/').append(generation);
        for (File f : files)
            s.append('/')
                    .append(f.getAbsolutePath().hashCode())
                    .append('-')
                    .append(f.length())
                    .append('-')
                    .append(f.lastModified());
        return s.toString();
    }

    static Targets load(File dir, String key) {
        File f = new File(dir, CACHE_NAME);
        if (!f.isFile() || f.length() > 32768) return null;
        try (DataInputStream in =
                new DataInputStream(new BufferedInputStream(new FileInputStream(f)))) {
            if (!key.equals(in.readUTF())) return null;
            Targets result = new Targets();
            for (Slot slot : Slot.values()) {
                int count = in.readUnsignedByte();
                if (count > MAX_PER_SLOT) return null;
                for (int i = 0; i < count; i++) {
                    String name = in.readUTF();
                    if (!name.matches("[a-zA-Z0-9_.$-]{1,350}")) return null;
                    result.add(slot, name);
                }
            }
            return in.read() == -1 ? result : null;
        } catch (IOException | SecurityException ignored) {
            return null;
        }
    }

    void save(File dir, String key) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Missing code cache");
        File tmp = File.createTempFile("bq-", ".tmp", dir);
        try {
            try (DataOutputStream out =
                    new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))) {
                out.writeUTF(key);
                for (Slot slot : Slot.values()) {
                    List<String> set = all(slot);
                    out.writeByte(set.size());
                    for (String name : set) out.writeUTF(name);
                }
            }
            if (!tmp.renameTo(new File(dir, CACHE_NAME)))
                throw new IOException("Cache write failed");
        } finally {
            if (tmp.exists()) tmp.delete();
        }
    }
}
