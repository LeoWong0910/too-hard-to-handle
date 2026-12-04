package com.leowong0910.toohardtohandle.client.mixin;

import com.leowong0910.toohardtohandle.client.TooHardToHandleClient;
import com.leowong0910.toohardtohandle.config.PrankConfig;
import net.minecraft.client.player.FirstPersonHandsAndItems;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Drives the primary first-person hand sink and view bob using tick-interpolated blend & charge values
 * so lowering and raising the hand stays completely smooth regardless of frame rate.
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
        float blend = TooHardToHandleClient.getSmoothHandBlend(partialTick);
        if (blend <= 0.001f) {
            return;
        }

        float charge = TooHardToHandleClient.getSmoothChargeRatio(partialTick);
        float force = 0.30f + (float) Math.pow(charge, 1.15) * 0.70f;
        float time = player.tickCount + partialTick;
        PrankConfig cfg = PrankConfig.get();

        // Single authoritative hand sink (FirstPersonShakeMixin no longer subtracts this a second time)
        float lower = blend * (cfg.handDropBase + force * cfg.handDropExtra);
        state.mainHandHeight = Math.max(-0.65f, state.mainHandHeight - lower);
        state.oldMainHandHeight = Math.max(-0.65f, state.oldMainHandHeight - lower);

        // Continuous smooth bob/pulse synced with the accelerating charge cadence
        float cadence = charge < 0.35f ? 4.0f : (charge < 0.70f ? 3.0f : 2.0f);
        float pulse = 0.5f + 0.5f * Mth.sin(time * (Mth.TWO_PI / cadence));
        float side = player.getMainArm() == HumanoidArm.LEFT ? -1.0f : 1.0f;

        float base = 1.9f + force * 2.1f;
        float s1 = Mth.sin(time * base * 0.55f);
        float s2 = Mth.cos(time * base * 1.61f * 0.55f + 0.8f);

        state.xBob += blend * ((s1 * 5.0f + s2 * 2.5f) * (1.0f + force * 1.8f) + pulse * force * 3.5f);
        state.yBob += blend * side * ((s2 * 4.5f + s1 * 2.2f) * (1.0f + force * 1.6f) + pulse * force * 3.0f);
    }
}
