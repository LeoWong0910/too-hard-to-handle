package com.leowong0910.toohardtohandle.client;

import com.leowong0910.toohardtohandle.TooHardToHandle;
import com.leowong0910.toohardtohandle.network.PrankPayloads;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Client side: hold-to-charge, charge bar, cooldown bar, white splash overlay with dripping foam, face particles.
 *
 * Default key is G; rebind it in Options -> Controls -> Key Binds (category: Too Hard To Handle).
 */
public class TooHardToHandleClient implements ClientModInitializer {
    @Nullable
    private static KeyMapping chargeKey;

    /** Current charge ticks (0 ~ CHARGE_TICKS). */
    private static int chargeTicks;
    /** Remaining cooldown ticks. */
    private static int cooldownTicks;
    /** Sound pulse timer. */
    private static int pulseTimer;

    /** Remaining ticks of the /ththshake hand-shake preview. */
    private static int shakePreviewTicks;
    /** Remaining ticks of the post-blast recoil animation (used by the mixin). */
    private static int blastKickTicks;
    private static final int BLAST_KICK_TICKS = 6;

    /** White overlay remaining / total ticks / max opacity / seed so every splat looks different. */
    private static int hitTicks;
    private static int hitTotalTicks = 1;
    private static float hitOpacity = 0.92f;
    private static int hitSeed;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(TooHardToHandle.id("pranks"));

        chargeKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key." + TooHardToHandle.MOD_ID + ".charge",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_G,
                category
        ));

        // The server told us we got hit -> start the white overlay
        ClientPlayNetworking.registerGlobalReceiver(PrankPayloads.HitPayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    hitTotalTicks = Math.max(1, payload.blurTicks());
                    hitTicks = hitTotalTicks;
                    hitOpacity = Mth.clamp(payload.maxOpacity(), 0.0f, 1.0f);
                    hitSeed = (int) (System.currentTimeMillis() & 0xFFFF);
                    TooHardToHandle.LOGGER.info("Hit overlay started ({} ticks, opacity {})", hitTotalTicks, hitOpacity);
                }));

        // /ththshake - preview the hand shake for 10 seconds without holding a key
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                // NOTE: a client command must not share its root with a server command, otherwise
                // /thth demo is captured by this "shake only" client tree ("Incorrect argument for command").
                dispatcher.register(ClientCommands.literal("ththshake").executes(ctx -> {
                    shakePreviewTicks = 200;
                    TooHardToHandle.LOGGER.info("Shake preview ON (200 ticks)");
                    return 1;
                })));

        // Somebody else is charging -> remember it for the third-person animation
        ClientPlayNetworking.registerGlobalReceiver(PrankPayloads.ChargeStatePayload.TYPE, (payload, context) ->
                context.client().execute(() -> OtherPlayerCharge.mark(payload.entityId(), payload.ratio())));

        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        HudElementRegistry.addLast(TooHardToHandle.id("prank_hud"), TooHardToHandleClient::renderHud);
    }

    private void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null || client.level == null) {
            chargeTicks = 0;
            return;
        }

        OtherPlayerCharge.tick();
        if (shakePreviewTicks > 0) {
            shakePreviewTicks--;
        }
        if (blastKickTicks > 0) {
            blastKickTicks--;
        }
        if (cooldownTicks > 0) {
            cooldownTicks--;
        }
        if (hitTicks > 0) {
            hitTicks--;
            spawnFaceParticles(client);
            if (hitTicks == 0) {
                TooHardToHandle.LOGGER.info("Hit overlay finished");
            }
        }

        boolean connected = ClientPlayNetworking.canSend(PrankPayloads.BlastPayload.TYPE);
        boolean holding = chargeKey != null && chargeKey.isDown() && connected && client.gui.screen() == null;

        if (holding && cooldownTicks == 0) {
            if (chargeTicks == 0) {
                TooHardToHandle.LOGGER.info("Charging started");
            }
            chargeTicks++;
            if (++pulseTimer >= 5) {
                pulseTimer = 0;
                ClientPlayNetworking.send(new PrankPayloads.ChargePulsePayload(getChargeRatio()));
            }
            if (chargeTicks >= TooHardToHandle.CHARGE_TICKS) {
                ClientPlayNetworking.send(new PrankPayloads.BlastPayload(1.0f));
                blastKickTicks = BLAST_KICK_TICKS;
                TooHardToHandle.LOGGER.info("Charge full -> Blast sent");
                chargeTicks = 0;
                pulseTimer = 0;
                cooldownTicks = TooHardToHandle.COOLDOWN_TICKS;
            }
        } else if (chargeTicks > 0) {
            // Releasing the key bleeds the charge away slowly
            chargeTicks--;
            pulseTimer = 0;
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

    /** Used by the mixin: post-blast recoil, 1 -> 0. */
    public static float getBlastKick() {
        return blastKickTicks <= 0 ? 0.0f : blastKickTicks / (float) BLAST_KICK_TICKS;
    }

    /** Used by the mixin: logs that the shake really got applied (diagnostics). */
    public static void logShakeApplied() {
        TooHardToHandle.LOGGER.info("First-person shake applied (ratio {})", getChargeRatio());
    }

    /** Used by the mixin: are we charging right now (hand shake)? */
    public static boolean isShaking() {
        return chargeTicks > 0 || shakePreviewTicks > 0;
    }

    /** Used by the mixin: charge ratio 0~1. */
    public static float getChargeRatio() {
        if (shakePreviewTicks > 0) {
            return 1.0f;
        }
        return Mth.clamp(chargeTicks / (float) TooHardToHandle.CHARGE_TICKS, 0.0f, 1.0f);
    }

    // =====================================================================
    // HUD
    // =====================================================================
    private static void renderHud(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        renderHitOverlay(graphics, width, height);
        renderChargeBar(graphics, width, height);
    }

    /** Hit overlay: 6 ticks of full white flash, then a fade-out while foam streaks run down. */
    private static void renderHitOverlay(GuiGraphicsExtractor graphics, int width, int height) {
        if (hitTicks <= 0) {
            return;
        }

        float elapsed = 1.0f - (hitTicks / (float) hitTotalTicks);   // 0 → 1
        boolean flash = hitTicks > hitTotalTicks - 6;                 // first 6 ticks are pure white
        float fade = Mth.clamp(1.0f - (elapsed - 0.10f) / 0.75f, 0.0f, 1.0f);
        float alpha = (flash ? 1.0f : fade) * hitOpacity;
        int a = (int) (alpha * 255.0f);
        if (a <= 0) {
            return;
        }

        graphics.fill(0, 0, width, height, (a << 24) | 0x00FFFFFF);

        // A few uneven, dense foam blobs (sliding slowly downwards)
        int blotchAlpha = Math.min(255, a + 25);
        int blotch = (blotchAlpha << 24) | 0x00FFFFFF;
        int slide = (int) (elapsed * height * 0.25f);
        graphics.fill(width / 10, height / 9 + slide, width / 10 + width / 3, height / 9 + height / 3 + slide, blotch);
        graphics.fill(width / 2 + width / 14, height / 4 + slide, width / 2 + width / 3, height / 4 + height / 3 + slide, blotch);

        // Foam streaks running down (hitSeed makes every splat a different shape)
        int drips = 7;
        for (int i = 0; i < drips; i++) {
            int seed = hitSeed + i * 977;
            int x = (int) (((seed % 100) / 100.0f) * 0.90f * width) + 8;
            int w = 8 + (seed / 7 % 34);
            float speed = 0.5f + (seed / 13 % 45) / 100.0f;
            float len = height * (0.14f + (seed / 23 % 18) / 100.0f);
            int top = (int) (-len + elapsed * speed * height * 1.5f);
            int dripAlpha = (int) (alpha * 200.0f);
            if (dripAlpha <= 0 || top > height) {
                continue;
            }
            graphics.fill(x, top, x + w, (int) Math.min(height, top + len), (dripAlpha << 24) | 0x00F8FAFC);
        }
    }

    /** Charge bar (flashes when full) + cooldown bar. */
    private static void renderChargeBar(GuiGraphicsExtractor graphics, int width, int height) {
        int barWidth = 96;
        int barHeight = 6;
        int x = (width - barWidth) / 2;
        int y = height - 54;

        if (chargeTicks > 0) {
            float ratio = getChargeRatio();
            graphics.fill(x - 1, y - 1, x + barWidth + 1, y + barHeight + 1, 0xB0101014);

            int filled = (int) (barWidth * ratio);
            int color;
            if (ratio >= 0.999f) {
                color = (Minecraft.getInstance().player != null && Minecraft.getInstance().player.tickCount % 4 < 2)
                        ? 0xFFFFF8B0 : 0xFFF8FAFC;
            } else {
                color = ratio > 0.7f ? 0xFFE2E8F0 : 0xFF94A3B8;
            }
            if (filled > 0) {
                graphics.fill(x, y, x + filled, y + barHeight, color);
            }
        }

        // Cooldown bar: a thin line that fills up to show when you can fire again
        if (cooldownTicks > 0 && chargeTicks == 0) {
            int cdWidth = 64;
            int cx = (width - cdWidth) / 2;
            int cy = y + barHeight + 3;
            graphics.fill(cx - 1, cy - 1, cx + cdWidth + 1, cy + 3, 0x90000000);
            float ready = 1.0f - cooldownTicks / (float) TooHardToHandle.COOLDOWN_TICKS;
            int w = (int) (cdWidth * ready);
            if (w > 0) {
                graphics.fill(cx, cy, cx + w, cy + 2, 0xFF64748B);
            }
        }
    }

}
