package com.leowong0910.toohardtohandle.client.mixin;

import com.leowong0910.toohardtohandle.client.TooHardToHandleClient;
import net.minecraft.client.player.FirstPersonHandsAndItems;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Changes the render state values directly (more reliable than touching the PoseStack):
 *  - mainHandHeight controls the hand's vertical position -> lower it while charging so the hand sinks down
 *  - xBob / yBob control the hand's rotation relative to the view (multiplied by 0.1 degrees) -> used for the shake
 *
 * This drives the main "hand height" pose; the PoseStack side only adds the fine shake.
 */
@Mixin(FirstPersonHandsAndItems.class)
public class FirstPersonHandHeightMixin {

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void toohardtohandle$lowerHand(
            LocalPlayer player,
            float partialTick,
            FirstPersonHandsAndItemsRenderState state,
            CallbackInfo ci
    ) {
        if (!TooHardToHandleClient.isShaking()) {
            return;
        }

        float charge = TooHardToHandleClient.getChargeRatio();
        float force = 0.30f + (float) Math.pow(charge, 1.15) * 0.70f;
        float time = player.tickCount + partialTick;

        // Sink the hand: main hand height -0.08 -> -0.32 (1.0 = fully raised)
        float lower = com.leowong0910.toohardtohandle.TooHardToHandle.HAND_DROP_BASE
                + force * com.leowong0910.toohardtohandle.TooHardToHandle.HAND_DROP_EXTRA;
        state.mainHandHeight = Math.max(-0.6f, state.mainHandHeight - lower);
        state.oldMainHandHeight = Math.max(-0.6f, state.oldMainHandHeight - lower);

        // Sideways / forward shake (units are "degrees x 10")
        float base = 1.9f + force * 2.1f;
        float s1 = Mth.sin(time * base * 0.55f);
        float s2 = Mth.cos(time * base * 1.61f * 0.55f + 0.8f);
        int beat = player.tickCount % 5;
        float thump = beat < 2 ? (1.0f - beat / 2.0f) : 0.0f;

        state.xBob += (s1 * 6.0f + s2 * 3.0f) * (1.0f + force * 2.2f) + thump * force * 5.0f;
        state.yBob += (s2 * 5.0f + s1 * 2.5f) * (1.0f + force * 2.0f) + thump * force * 4.0f;
    }
}
