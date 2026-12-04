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
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * First-person 3D bottle-shaking motion and post-blast recoil.
 * Vertical hand sink is handled solely by FirstPersonHandHeightMixin; this mixin applies
 * FPS-independent lateral pull-in, multi-frequency wrist rotation, smooth thump pulses, and recoil.
 */
@Mixin(FirstPersonHandsAndItemsRenderer.class)
public class FirstPersonShakeMixin {

    @Inject(method = "submitHandsWithItems", at = @At("HEAD"))
    private void toohardtohandle$shake(
            float tickDelta,
            PoseStack matrices,
            SubmitNodeCollector collector,
            PlayerRenderState playerState,
            FirstPersonHandsAndItemsRenderState handState,
            CallbackInfo ci
    ) {
        float blend = TooHardToHandleClient.getSmoothHandBlend(tickDelta);
        float kick = TooHardToHandleClient.getSmoothBlastKick(tickDelta);
        if (blend <= 0.001f && kick <= 0.001f) {
            return;
        }

        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }

        float side = player.getMainArm() == HumanoidArm.LEFT ? -1.0f : 1.0f;
        float time = player.tickCount + tickDelta;

        if (blend > 0.001f) {
            float charge = TooHardToHandleClient.getSmoothChargeRatio(tickDelta);
            float force = 0.30f + (float) Math.pow(charge, 1.15) * 0.70f;

            // Continuous sine thump synced with the accelerating charge pulse cadence (no integer-tick stepping)
            float cadence = charge < 0.35f ? 4.0f : (charge < 0.70f ? 3.0f : 2.0f);
            float thump = 0.5f + 0.5f * Mth.sin(time * (Mth.TWO_PI / cadence));
            float pullIn = blend * (0.03f + force * 0.06f);

            float base = 1.9f + force * 2.1f;
            float s1 = Mth.sin(time * base * 0.55f);
            float s2 = Mth.sin(time * base * 2.31f * 0.55f + 1.7f);
            float s3 = Mth.cos(time * base * 0.767f * 0.55f + 0.9f);
            float grain = Mth.sin(time * 7.13f) * Mth.cos(time * 3.71f);

            float ampY = blend * force * (0.028f + 0.040f * thump);
            float dy = (s1 * 0.62f + s2 * 0.38f + grain * 0.10f) * ampY - blend * force * 0.018f;
            float dx = side * blend * (s2 * 0.55f + s3 * 0.45f) * force * 0.020f;
            float dz = -pullIn - blend * (force * 0.020f + thump * force * 0.010f);

            float roll = side * blend * (s1 * 0.70f + s3 * 0.30f) * (2.0f + force * 14.0f) * (1.0f + thump * 0.45f);
            float pitch = blend * (s2 * 0.60f + s1 * 0.40f) * (1.5f + force * 8.5f) * (1.0f + thump * 0.35f);
            float yaw = side * blend * (s3 * (0.8f + force * 5.0f) * 0.5f + grain * force * 1.5f);

            matrices.translate(dx, dy, dz);
            matrices.rotateDegrees(Axis.YP, yaw);
            matrices.rotateDegrees(Axis.XP, pitch + blend * (10.0f + force * 10.0f));
            matrices.rotateDegrees(Axis.ZP, roll);
        }

        if (kick > 0.001f) {
            float e = kick * kick;
            matrices.translate(0.0f, -0.05f * e, -0.09f * e);
            matrices.rotateDegrees(Axis.XP, -11.0f * e);
            matrices.rotateDegrees(Axis.ZP, side * 4.0f * e);
        }
    }
}
