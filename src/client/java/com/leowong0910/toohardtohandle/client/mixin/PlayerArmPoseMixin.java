package com.leowong0910.toohardtohandle.client.mixin;

import com.leowong0910.toohardtohandle.client.ChargingState;

import com.leowong0910.toohardtohandle.TooHardToHandle;
import com.leowong0910.toohardtohandle.client.TooHardToHandleClient;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Third person: a charging player lowers their right arm (hanging in front of the body) and shakes it.
 * The local player sees the same thing when pressing F5.
 */
@Mixin(PlayerModel.class)
public class PlayerArmPoseMixin {

    private static int debugCounter;

    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("TAIL"))
    private void toohardtohandle$lowerChargingArm(AvatarRenderState state, CallbackInfo ci) {
        ChargingState charging = (ChargingState) (Object) state;
        // Others: from the server broadcast map; ourselves (F5): distanceToCameraSq ~ 0, use the local charge state
        boolean selfInThirdPerson = state.distanceToCameraSq < 0.01 && TooHardToHandleClient.isShaking();
        if (!charging.thth$isCharging() && !selfInThirdPerson) {
            return;
        }

        float ratio = Mth.clamp(
                selfInThirdPerson ? TooHardToHandleClient.getChargeRatio() : charging.thth$getRatio(),
                0.0f, 1.0f);
        if (++debugCounter % 40 == 0) {
            TooHardToHandle.LOGGER.info("Third-person arm pose applied (ratio {})", ratio);
        }
        PlayerModel model = (PlayerModel) (Object) this;
        float t = state.ageInTicks * 0.75f;

        // Arm hangs down (xRot closer to 0 = closer to the body / lower), a bit more as the charge grows
        float base = TooHardToHandle.THIRD_PERSON_ARM_XROT - ratio * 0.15f;
        model.rightArm.xRot = base + Mth.sin(t) * 0.12f * ratio;
        model.rightArm.yRot = 0.14f + Mth.cos(t * 1.27f) * 0.07f * ratio;
        // Measured: for the right arm a negative zRot is what pulls it towards the body centre line
        model.rightArm.zRot = TooHardToHandle.THIRD_PERSON_ARM_ZROT
                - ratio * 0.10f
                + Mth.cos(t * 0.93f) * 0.08f * ratio;
    }
}
