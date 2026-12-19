package dev.biliquiet.module;

import static dev.biliquiet.module.Targets.Slot.*;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;

public final class DiscoveryTest {
    static int checks;

    static void expect(Targets t, Targets.Slot slot, String suffix) throws Exception {
        if (!t.one(slot).endsWith("." + suffix)) throw new AssertionError(slot + " " + t);
        checks++;
    }

    public static void main(String[] args) throws Exception {
        File blue = new File(args[0], "Blue/client.zip");
        File green = new File(args[0], "Green/client.zip");
        for (File sample : Arrays.asList(blue, green)) {
            String tag = sample.getParentFile().getName();
            Targets t = DexIndex.scan(Collections.singletonList(sample));
            expect(t, UPPER, tag + "Banner");
            expect(t, PAUSE_RESULT, tag + "Result");
            expect(t, PAUSE_CODEC, tag + "Decoder");
            expect(t, BUILDER, "DefaultRouteRequest$" + tag + "Child");
            expect(t, PARENT, "AbstractRouteRequest$" + tag + "Base");
            expect(t, MODE, tag + "Mode");
            expect(t, KNTR_MODE, tag + "Provider");
            expect(t, FEED, tag + "Home");
            expect(t, HOT, tag + "Popular");
            expect(t, SEARCH_ITEM, tag + "Item");
            expect(t, SEARCH_CM, tag + "Item$Promotion");
            expect(t, SEARCH_AD, tag + "Data");
        }
        Targets both = DexIndex.scan(Arrays.asList(blue, green));
        if (both.all(UPPER).size() != 2) throw new AssertionError("split candidates");
        try {
            both.one(UPPER);
            throw new AssertionError("ambiguous match");
        } catch (ClassNotFoundException expected) {
            checks += 2;
        }
        System.out.println("Discovery checks passed: " + checks);
    }
}
