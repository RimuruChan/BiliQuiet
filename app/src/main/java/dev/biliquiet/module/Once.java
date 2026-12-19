package dev.biliquiet.module;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.HashSet;

/** Implementation uses identity, never invoking a host model's equals/hashCode or retaining it. */
final class Once {
    private final ReferenceQueue<Object> stale = new ReferenceQueue<>();
    private final HashSet<Key> seen = new HashSet<>();

    synchronized boolean first(Object data) {
        if (data == null) return false;
        for (Object key; (key = stale.poll()) != null; ) seen.remove(key);
        return seen.add(new Key(data, stale));
    }

    private static final class Key extends WeakReference<Object> {
        final int hash;

        Key(Object data, ReferenceQueue<Object> queue) {
            super(data, queue);
            hash = System.identityHashCode(data);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            Object data = get();
            return data != null && other instanceof Key && data == ((Key) other).get();
        }
    }
}
