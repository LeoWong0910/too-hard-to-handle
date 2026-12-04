package com.leowong0910.toohardtohandle.client.mixin;

import com.leowong0910.toohardtohandle.client.ChargingState;
import com.leowong0910.toohardtohandle.client.OtherPlayerCharge;
import com.leowong0910.toohardtohandle.client.TooHardToHandleClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Writes smooth charging blend, ratio, and dominant arm into AvatarRenderState.
 * Checks entity identity directly so local player F5 works immediately with zero packet delay.
 */
@Mixin(AvatarRenderer.class)
public class AvatarChargingMixin {

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void toohardtohandle$flagCharging(Avatar entity, AvatarRenderState state, float partialTick, CallbackInfo ci) {
        boolean isSelf = (entity == Minecraft.getInstance().player);
        float blend = isSelf
                ? TooHardToHandleClient.getSmoothHandBlend(partialTick)
                : OtherPlayerCharge.getSmoothBlend(entity.getId(), partialTick);
        float ratio = isSelf
                ? TooHardToHandleClient.getSmoothChargeRatio(partialTick)
                : OtherPlayerCharge.getSmoothRatio(entity.getId(), partialTick);
        boolean leftHanded = entity.getMainArm() == HumanoidArm.LEFT;
        ((ChargingState) state).thth$setCharging(blend, ratio, leftHanded);
    }
}
