package com.leowong0910.toohardtohandle.client;

import net.minecraft.util.Mth;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Client-side record of other players charging (broadcast by the server via ChargeStatePayload).
 * Tracks smooth blend weights and ratios so third-person arm poses ease in and retract cleanly.
 */
public final class OtherPlayerCharge {
    private static final class State {
        float prevBlend;
        float blend;
        float prevRatio;
        float ratio;
        float targetRatio;
        int ttl;
        boolean retracting;
    }

    private static final Map<Integer, State> CHARGING = new HashMap<>();
    private static final int LIFETIME_TICKS = 12;

    private OtherPlayerCharge() {}

    public static void mark(int entityId, float ratio) {
        if (ratio <= 0.0f) {
            State existing = CHARGING.get(entityId);
            if (existing != null) {
                existing.retracting = true;
                existing.ttl = 0;
            }
            return;
        }
        float clamped = Mth.clamp(ratio, 0.0f, 1.0f);
        State state = CHARGING.computeIfAbsent(entityId, id -> new State());
        state.retracting = false;
        state.targetRatio = clamped;
        state.ttl = LIFETIME_TICKS;
    }

    public static float getSmoothBlend(int entityId, float partialTick) {
        State state = CHARGING.get(entityId);
        return state == null ? 0.0f : Mth.lerp(partialTick, state.prevBlend, state.blend);
    }

    public static float getSmoothRatio(int entityId, float partialTick) {
        State state = CHARGING.get(entityId);
        return state == null ? 0.0f : Mth.lerp(partialTick, state.prevRatio, state.ratio);
    }

    public static void tick() {
        if (CHARGING.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<Integer, State>> it = CHARGING.entrySet().iterator();
        while (it.hasNext()) {
            State s = it.next().getValue();
            s.prevBlend = s.blend;
            s.prevRatio = s.ratio;
            if (!s.retracting) {
                s.blend = Math.min(1.0f, s.blend + 0.34f);
                s.ratio += (s.targetRatio - s.ratio) * 0.45f;
                if (--s.ttl <= 0) {
                    s.retracting = true;
                }
            } else {
                s.blend = Math.max(0.0f, s.blend - 0.24f);
                if (s.blend <= 0.001f) {
                    it.remove();
                }
            }
        }
    }

    public static void clear() {
        CHARGING.clear();
    }
}
