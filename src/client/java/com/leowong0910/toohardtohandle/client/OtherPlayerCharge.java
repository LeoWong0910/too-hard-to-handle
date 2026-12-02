package com.leowong0910.toohardtohandle.client;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Client-side record of "other players are charging" (broadcast by the server via ChargeStatePayload).
 * Key is the entity id, value is the remaining ticks + the charge ratio.
 */
public final class OtherPlayerCharge {
    private record Entry(float ratio, int ticks) {}

    private static final Map<Integer, Entry> CHARGING = new HashMap<>();
    private static final int LIFETIME_TICKS = 25;

    private OtherPlayerCharge() {}

    public static void mark(int entityId, float ratio) {
        CHARGING.put(entityId, new Entry(ratio, LIFETIME_TICKS));
    }

    public static boolean isCharging(int entityId) {
        Entry entry = CHARGING.get(entityId);
        return entry != null && entry.ticks() > 0;
    }

    public static float getRatio(int entityId) {
        Entry entry = CHARGING.get(entityId);
        return entry == null ? 0.0f : entry.ratio();
    }

    public static void tick() {
        if (CHARGING.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<Integer, Entry>> it = CHARGING.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Entry> e = it.next();
            int left = e.getValue().ticks() - 1;
            if (left <= 0) {
                it.remove();
            } else {
                e.setValue(new Entry(e.getValue().ratio(), left));
            }
        }
    }

    public static void clear() {
        CHARGING.clear();
    }
}
