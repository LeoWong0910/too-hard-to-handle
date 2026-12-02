package com.leowong0910.toohardtohandle.client.mixin;

import com.leowong0910.toohardtohandle.client.TooHardToHandleClient;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * First-person "bottle shaking" animation.
 *
 * MC 26.3 has no HeldItemRenderer, so we hook FirstPersonHandsAndItemsRenderer.submitHandsWithItems
 * and offset/rotate the PoseStack right before submission.
 *
 * The realism comes from four things:
 *  1. Three incommensurate frequencies (1.0 / 2.31 / 0.767) plus a little grain, so it never looks like a plain sine wave.
 *  2. A "thump" impulse every 5 ticks, synced with the server-side fizz, so it looks like a real shake.
 *  3. While charging the hand is pulled towards the body (-Z) and slightly down (-Y), as if gripping the bottle.
 *  4. A short reversed recoil kick when firing (TooHardToHandleClient.getBlastKick).
 *
 * Amplitude is scaled by pow(charge, 1.35): barely visible at first, genuinely wild when almost full.
 */
@Mixin(FirstPersonHandsAndItemsRenderer.class)
public class FirstPersonShakeMixin {

    private static boolean loggedOnce;
    /** Smoothed sink amount, so the hand does not pop when a charge starts. */
    private static float smoothLower;

    @Inject(method = "submitHandsWithItems", at = @At("HEAD"))
    private void toohardtohandle$shake(
            float tickDelta,
            PoseStack matrices,
            SubmitNodeCollector collector,
            PlayerRenderState playerState,
            FirstPersonHandsAndItemsRenderState handState,
            CallbackInfo ci
    ) {
        boolean shaking = TooHardToHandleClient.isShaking();
        float kick = TooHardToHandleClient.getBlastKick();

        if (!shaking && kick <= 0.0f) {
            loggedOnce = false;
            smoothLower = 0.0f;
            return;
        }

        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        if (shaking && !loggedOnce) {
            loggedOnce = true;
            TooHardToHandleClient.logShakeApplied();
        }

        float time = player.tickCount + tickDelta;

        if (shaking) {
            float charge = TooHardToHandleClient.getChargeRatio();
            // Even at 0 charge it has to be visible (0.30), growing to 1.0 at full charge
            float force = 0.30f + (float) Math.pow(charge, 1.15) * 0.70f;

            // ---- Base pose: while charging the hand sinks to the lower part of the screen (smoothly, no snapping) ----
            smoothLower += ((com.leowong0910.toohardtohandle.TooHardToHandle.HAND_DROP_BASE
                    + force * com.leowong0910.toohardtohandle.TooHardToHandle.HAND_DROP_EXTRA) - smoothLower) * 0.40f;
            float lower = smoothLower;
            float pullIn = (0.03f + force * 0.06f);

            // Three frequencies (the 0.55 factor brings "radians per tick" down to a sane speed)
            float base = 1.9f + force * 2.1f;
            float s1 = Mth.sin(time * base * 0.55f);                     // primary
            float s2 = Mth.sin(time * base * 2.31f * 0.55f + 1.7f);      // harmonic (non-integer ratio -> irregular)
            float s3 = Mth.cos(time * base * 0.767f * 0.55f + 0.9f);     // slow sway
            float grain = Mth.sin(time * 7.13f) * Mth.cos(time * 3.71f); // hand-tremor grain

            // One "thump" every 5 ticks, synced with the ChargePulsePayload fizz
            int beat = player.tickCount % 5;
            float thump = beat < 2 ? (1.0f - beat / 2.0f) : 0.0f;

            // Position: mostly vertical (shaking), a bit horizontal, overall pulled in and down
            float ampY = force * (0.030f + 0.045f * thump);
            float dy = (s1 * 0.62f + s2 * 0.38f + grain * 0.10f) * ampY - force * 0.022f;
            float dx = (s2 * 0.55f + s3 * 0.45f) * force * 0.020f;
            float dz = -(force * 0.020f) - thump * force * 0.010f;

            // Rotation: wrist roll is the biggest, then pitch, then yaw (how a real hand shakes a held object)
            float roll = (s1 * 0.70f + s3 * 0.30f) * (2.0f + force * 15.0f) * (1.0f + thump * 0.55f);
            float pitch = (s2 * 0.60f + s1 * 0.40f) * (1.5f + force * 9.0f) * (1.0f + thump * 0.45f);
            float yaw = s3 * (0.8f + force * 5.0f) * 0.5f + grain * force * 1.5f;

            // Sink first (that is the main pose), then layer the shake on top
            matrices.translate(dx, dy - lower, dz - pullIn);
            matrices.rotateDegrees(Axis.YP, yaw);
            matrices.rotateDegrees(Axis.XP, pitch + 12.0f + force * 12.0f);
            matrices.rotateDegrees(Axis.ZP, roll);
        }

        // Recoil after firing: short, jerks backwards and downwards, then snaps back to zero
        if (kick > 0.0f) {
            float e = kick * kick;                 // the closer to 0, the faster it decays
            matrices.translate(0.0f, -0.05f * e, -0.09f * e);
            matrices.rotateDegrees(Axis.XP, -11.0f * e);
            matrices.rotateDegrees(Axis.ZP, 4.0f * e);
        }
    }
}
