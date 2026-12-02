package com.leowong0910.toohardtohandle.network;

import com.leowong0910.toohardtohandle.TooHardToHandle;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * The three packets exchanged between client and server.
 * All of them are records + StreamCodec, no hand-written read/write.
 */
public final class PrankPayloads {
    private PrankPayloads() {}

    private static CustomPacketPayload.Type<?> type(String path) {
        return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(TooHardToHandle.MOD_ID, path));
    }

    /** C2S: sent every few ticks while charging so nearby players hear the fizz (volume rises with the charge). */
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

    /** S2C: this player is charging (entityId + ratio), so other clients lower and shake their arm. */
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

    /** S2C: you got hit -> the client lays a white overlay for blurTicks. */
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
}
