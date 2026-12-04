package com.leowong0910.toohardtohandle.client;

import com.leowong0910.toohardtohandle.TooHardToHandle;
import com.leowong0910.toohardtohandle.config.PrankConfig;
import com.leowong0910.toohardtohandle.network.PrankPayloads;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Client side: hold-to-charge, synced limits, tick-interpolated animations, disconnect cleanup,
 * face particles, and delegation to PrankHudRenderer.
 *
 * Default key is G; rebind it in Options -> Controls -> Key Binds (category: Too Hard To Handle).
 */
public class TooHardToHandleClient implements ClientModInitializer {
    @Nullable
    private static KeyMapping chargeKey;

    // ---- Server-synced limits & usage ----
    private static int maxChargeTicks = TooHardToHandle.CHARGE_TICKS;
    private static int maxCooldownTicks = TooHardToHandle.COOLDOWN_TICKS;
    private static int dailyLimit = TooHardToHandle.DAILY_LIMIT;
    private static int usedToday;

    // ---- Tick state & previous-tick snapshots for smooth partialTick interpolation ----
    private static int prevChargeTicks;
    private static int chargeTicks;
    private static int prevCooldownTicks;
    private static int cooldownTicks;
    private static int pulseTimer;
    private static boolean wasHoldingCharge;

    private static int shakePreviewTicks;
    private static int prevBlastKickTicks;
    private static int blastKickTicks;
    private static final int BLAST_KICK_TICKS = 6;

    private static float prevHandBlend;
    private static float handBlend;

    private static int prevReadyFlashTicks;
    private static int readyFlashTicks;
    private static final int READY_FLASH_TICKS = 10;

    private static int prevHitTicks;
    private static int hitTicks;
    private static int hitTotalTicks = 1;
    private static float hitOpacity = 0.92f;
    private static int hitSeed;

    @Override
    public void onInitializeClient() {
        PrankConfig cfg = PrankConfig.get();
        maxChargeTicks = Math.max(1, cfg.chargeTicks);
        maxCooldownTicks = Math.max(0, cfg.cooldownTicks);
        dailyLimit = Math.max(0, cfg.dailyLimit);

        KeyMapping.Category category = KeyMapping.Category.register(TooHardToHandle.id("pranks"));
        chargeKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key." + TooHardToHandle.MOD_ID + ".charge",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_G,
                category
        ));

        ClientPlayNetworking.registerGlobalReceiver(PrankPayloads.HitPayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    hitTotalTicks = Math.max(1, payload.blurTicks());
                    hitTicks = hitTotalTicks;
                    prevHitTicks = hitTotalTicks;
                    hitOpacity = Mth.clamp(payload.maxOpacity(), 0.0f, 1.0f);
                    hitSeed = (int) (System.currentTimeMillis() & 0xFFFF);
                    TooHardToHandle.LOGGER.debug("Hit overlay started ({} ticks, opacity {})", hitTotalTicks, hitOpacity);
                }));

        ClientPlayNetworking.registerGlobalReceiver(PrankPayloads.ChargeStatePayload.TYPE, (payload, context) ->
                context.client().execute(() -> OtherPlayerCharge.mark(payload.entityId(), payload.ratio())));

        ClientPlayNetworking.registerGlobalReceiver(PrankPayloads.SyncStatePayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    maxChargeTicks = Math.max(1, payload.chargeTicks());
                    maxCooldownTicks = Math.max(0, payload.cooldownTicks());
                    dailyLimit = Math.max(0, payload.dailyLimit());
                    usedToday = Math.max(0, payload.usedToday());
                    int syncedCd = Math.max(0, payload.remainingCooldownTicks());
                    if (Math.abs(cooldownTicks - syncedCd) > 2 || syncedCd == 0) {
                        cooldownTicks = syncedCd;
                        prevCooldownTicks = syncedCd;
                    }
                }));

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(TooHardToHandleClient::resetState));

        // /ththshake - preview the hand shake for 10 seconds without holding a key
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommands.literal("ththshake").executes(ctx -> {
                    shakePreviewTicks = 200;
                    ctx.getSource().sendFeedback(
                            Component.translatable("message." + TooHardToHandle.MOD_ID + ".shake_preview")
                                    .withStyle(ChatFormatting.GRAY));
                    TooHardToHandle.LOGGER.debug("Shake preview ON (200 ticks)");
                    return 1;
                })));

        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        HudElementRegistry.addLast(TooHardToHandle.id("prank_hud"), PrankHudRenderer::render);
    }

    private static void resetState() {
        prevChargeTicks = 0;
        chargeTicks = 0;
        prevCooldownTicks = 0;
        cooldownTicks = 0;
        pulseTimer = 0;
        wasHoldingCharge = false;
        shakePreviewTicks = 0;
        prevBlastKickTicks = 0;
        blastKickTicks = 0;
        prevHandBlend = 0.0f;
        handBlend = 0.0f;
        prevReadyFlashTicks = 0;
        readyFlashTicks = 0;
        prevHitTicks = 0;
        hitTicks = 0;
        hitTotalTicks = 1;
        usedToday = 0;
        OtherPlayerCharge.clear();
    }

    private void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null || client.level == null) {
            resetState();
            return;
        }

        prevChargeTicks = chargeTicks;
        prevCooldownTicks = cooldownTicks;
        prevHitTicks = hitTicks;
        prevBlastKickTicks = blastKickTicks;
        prevHandBlend = handBlend;
        prevReadyFlashTicks = readyFlashTicks;

        OtherPlayerCharge.tick();
        if (shakePreviewTicks > 0) {
            shakePreviewTicks--;
        }
        if (blastKickTicks > 0) {
            blastKickTicks--;
        }
        if (readyFlashTicks > 0) {
            readyFlashTicks--;
        }
        if (cooldownTicks > 0) {
            cooldownTicks--;
            if (cooldownTicks == 0) {
                readyFlashTicks = READY_FLASH_TICKS;
            }
        }
        if (hitTicks > 0) {
            hitTicks--;
            spawnFaceParticles(client);
        }

        boolean connected = ClientPlayNetworking.canSend(PrankPayloads.BlastPayload.TYPE);
        boolean canPrank = player.isAlive() && !player.isSpectator();
        boolean holding = chargeKey != null && chargeKey.isDown() && connected
                && canPrank && client.gui.screen() == null;
        int targetChargeTicks = Math.max(1, maxChargeTicks);

        if (holding && cooldownTicks == 0) {
            if (chargeTicks == 0) {
                TooHardToHandle.LOGGER.debug("Charging started");
            }
            chargeTicks++;
            float ratio = Mth.clamp(chargeTicks / (float) targetChargeTicks, 0.0f, 1.0f);
            // Accelerating cadence: 4t -> 3t -> 2t (10 Hz slime walking steps near full charge)
            int interval = ratio < 0.35f ? 4 : (ratio < 0.70f ? 3 : 2);
            if (chargeTicks == 1 || ++pulseTimer >= interval) {
                pulseTimer = 0;
                ClientPlayNetworking.send(new PrankPayloads.ChargePulsePayload(Math.max(0.05f, ratio)));
            }
            wasHoldingCharge = true;

            if (chargeTicks >= targetChargeTicks) {
                ClientPlayNetworking.send(new PrankPayloads.BlastPayload(1.0f));
                blastKickTicks = BLAST_KICK_TICKS;
                TooHardToHandle.LOGGER.debug("Charge full -> Blast sent");
                chargeTicks = 0;
                pulseTimer = 0;
                cooldownTicks = maxCooldownTicks;
                wasHoldingCharge = false;
            }
        } else {
            if (wasHoldingCharge && connected) {
                ClientPlayNetworking.send(new PrankPayloads.ChargePulsePayload(0.0f));
            }
            wasHoldingCharge = false;
            if (chargeTicks > 0) {
                chargeTicks--;
                pulseTimer = 0;
            }
        }

        if (isShaking()) {
            handBlend = Math.min(1.0f, handBlend + 0.32f);
        } else {
            handBlend = Math.max(0.0f, handBlend - 0.25f);
        }
    }

    /** Spawns white particles right in front of our own camera (the server-side layer is for everyone else). */
    private static void spawnFaceParticles(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null || client.level == null) {
            return;
        }
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        double d = 0.5;
        double x = eye.x + look.x * d;
        double y = eye.y + look.y * d - 0.12;
        double z = eye.z + look.z * d;
        int count = hitTicks > hitTotalTicks / 2 ? 2 : 1;
        for (int i = 0; i < count; i++) {
            double ox = (client.level.getRandom().nextDouble() - 0.5) * 0.55;
            double oy = (client.level.getRandom().nextDouble() - 0.5) * 0.35;
            double oz = (client.level.getRandom().nextDouble() - 0.5) * 0.55;
            client.level.addParticle(ParticleTypes.SNOWFLAKE, x + ox, y + oy, z + oz, 0.0, -0.01, 0.0);
        }
    }

    // ---- Smooth partial-tick getters for Mixins and HUD ----

    public static boolean isShaking() {
        return chargeTicks > 0 || shakePreviewTicks > 0;
    }

    public static float getSmoothHandBlend(float partialTick) {
        return Mth.clamp(Mth.lerp(partialTick, prevHandBlend, handBlend), 0.0f, 1.0f);
    }

    public static float getSmoothChargeRatio(float partialTick) {
        if (shakePreviewTicks > 0) {
            return 1.0f;
        }
        float smooth = Mth.lerp(partialTick, prevChargeTicks, chargeTicks);
        return Mth.clamp(smooth / (float) Math.max(1, maxChargeTicks), 0.0f, 1.0f);
    }

    public static float getSmoothBlastKick(float partialTick) {
        float smooth = Mth.lerp(partialTick, prevBlastKickTicks, blastKickTicks);
        return smooth <= 0.0f ? 0.0f : Mth.clamp(smooth / (float) BLAST_KICK_TICKS, 0.0f, 1.0f);
    }

    public static boolean isChargingHudVisible() {
        return chargeTicks > 0 || prevChargeTicks > 0;
    }

    public static float getSmoothCooldownTicks(float partialTick) {
        return Math.max(0.0f, Mth.lerp(partialTick, prevCooldownTicks, cooldownTicks));
    }

    public static int getMaxCooldownTicks() {
        return maxCooldownTicks;
    }

    public static float getSmoothReadyFlash(float partialTick) {
        float smooth = Mth.lerp(partialTick, prevReadyFlashTicks, readyFlashTicks);
        return smooth <= 0.0f ? 0.0f : Mth.clamp(smooth / (float) READY_FLASH_TICKS, 0.0f, 1.0f);
    }

    public static int getDailyLimit() {
        return dailyLimit;
    }

    public static int getUsedToday() {
        return usedToday;
    }

    public static float getSmoothHitTicks(float partialTick) {
        return Math.max(0.0f, Mth.lerp(partialTick, prevHitTicks, hitTicks));
    }

    public static int getHitTotalTicks() {
        return hitTotalTicks;
    }

    public static float getHitOpacity() {
        return hitOpacity;
    }

    public static int getHitSeed() {
        return hitSeed;
    }

    public static float getRenderTime(float partialTick) {
        LocalPlayer player = Minecraft.getInstance().player;
        return player == null ? partialTick : player.tickCount + partialTick;
    }
}
