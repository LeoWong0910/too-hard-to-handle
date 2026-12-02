package com.leowong0910.toohardtohandle.client.mixin;

import com.leowong0910.toohardtohandle.client.ChargingState;

import com.leowong0910.toohardtohandle.client.OtherPlayerCharge;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Writes "this player is charging" into the render state so PlayerArmPoseMixin can read it. */
@Mixin(AvatarRenderer.class)
public class AvatarChargingMixin {

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void toohardtohandle$flagCharging(Avatar entity, AvatarRenderState state, float partialTick, CallbackInfo ci) {
        int id = entity.getId();
        boolean charging = OtherPlayerCharge.isCharging(id);
        ((ChargingState) state).thth$setCharging(charging, charging ? OtherPlayerCharge.getRatio(id) : 0.0f);
    }
}
