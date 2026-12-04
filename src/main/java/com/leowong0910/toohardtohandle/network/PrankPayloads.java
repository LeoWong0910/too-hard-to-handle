package com.leowong0910.toohardtohandle.network;

import com.leowong0910.toohardtohandle.TooHardToHandle;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * The five packets exchanged between client and server.
 * All of them are records + StreamCodec, no hand-written read/write.
 */
public final class PrankPayloads {
    private PrankPayloads() {}

    /**
     * C2S: sent periodically while charging so nearby players hear the charge sound and see the arm shake.
     * {@code ratio <= 0.0f} signals that the player stopped charging early so nearby clients can retract smoothly.
     */
    public record ChargePulsePayload(float ratio) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<ChargePulsePayload> TYPE =
                new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(TooHardToHandle.MOD_ID, "charge_pulse"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ChargePulsePayload> CODEC =
                StreamCodec.composite(ByteBufCodecs.FLOAT, ChargePulsePayload::ratio, ChargePulsePayload::new);

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** C2S: the charge is full, fire! The server decides hits and effects. */
    public record BlastPayload(float power) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<BlastPayload> TYPE =
                new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(TooHardToHandle.MOD_ID, "blast"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BlastPayload> CODEC =
                StreamCodec.composite(ByteBufCodecs.FLOAT, BlastPayload::power, BlastPayload::new);

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * S2C: this player is charging (entityId + ratio), so other clients lower and shake their arm.
     * {@code ratio <= 0.0f} tells clients to smoothly stop the third-person arm pose.
     */
    public record ChargeStatePayload(int entityId, float ratio) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<ChargeStatePayload> TYPE =
                new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(TooHardToHandle.MOD_ID, "charge_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ChargeStatePayload> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ChargeStatePayload::entityId,
                ByteBufCodecs.FLOAT, ChargeStatePayload::ratio,
                ChargeStatePayload::new
        );

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** S2C: you got hit -> the client lays a foam splash overlay for blurTicks. */
    public record HitPayload(int blurTicks, float maxOpacity) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<HitPayload> TYPE =
                new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(TooHardToHandle.MOD_ID, "hit"));
        public static final StreamCodec<RegistryFriendlyByteBuf, HitPayload> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, HitPayload::blurTicks,
                ByteBufCodecs.FLOAT, HitPayload::maxOpacity,
                HitPayload::new
        );

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** S2C: syncs server-configured limits and this player's daily usage & cooldown to the client HUD. */
    public record SyncStatePayload(
            int chargeTicks,
            int cooldownTicks,
            int dailyLimit,
            int usedToday,
            int remainingCooldownTicks
    ) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<SyncStatePayload> TYPE =
                new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(TooHardToHandle.MOD_ID, "sync_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SyncStatePayload> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, SyncStatePayload::chargeTicks,
                ByteBufCodecs.VAR_INT, SyncStatePayload::cooldownTicks,
                ByteBufCodecs.VAR_INT, SyncStatePayload::dailyLimit,
                ByteBufCodecs.VAR_INT, SyncStatePayload::usedToday,
                ByteBufCodecs.VAR_INT, SyncStatePayload::remainingCooldownTicks,
                SyncStatePayload::new
        );

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
