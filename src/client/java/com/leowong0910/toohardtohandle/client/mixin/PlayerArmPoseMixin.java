package com.leowong0910.toohardtohandle.client.mixin;

import com.leowong0910.toohardtohandle.client.ChargingState;
import com.leowong0910.toohardtohandle.config.PrankConfig;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Third person: a charging player lowers their dominant arm in front of the body and shakes it.
 * Supports left-handed players and blends smoothly in/out via ChargingState.
 */
@Mixin(PlayerModel.class)
public class PlayerArmPoseMixin {

    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("TAIL"))
    private void toohardtohandle$lowerChargingArm(AvatarRenderState state, CallbackInfo ci) {
        ChargingState charging = (ChargingState) (Object) state;
        float blend = Mth.clamp(charging.thth$getBlend(), 0.0f, 1.0f);
        if (blend <= 0.001f) {
            return;
        }

        float ratio = Mth.clamp(charging.thth$getRatio(), 0.0f, 1.0f);
        boolean leftHanded = charging.thth$isLeftHanded();
        PlayerModel model = (PlayerModel) (Object) this;
        ModelPart arm = leftHanded ? model.leftArm : model.rightArm;
        float side = leftHanded ? -1.0f : 1.0f;

        PrankConfig cfg = PrankConfig.get();
        float t = state.ageInTicks * (0.70f + ratio * 0.35f);
        float shake = 0.25f + ratio * 0.75f;

        float targetXRot = cfg.thirdPersonArmXRot - ratio * 0.16f + Mth.sin(t) * 0.14f * shake;
        float targetYRot = side * (0.14f + Mth.cos(t * 1.27f) * 0.07f * shake);
        float targetZRot = side * (cfg.thirdPersonArmZRot - ratio * 0.10f + Mth.cos(t * 0.93f) * 0.08f * shake);

        arm.xRot = Mth.lerp(blend, arm.xRot, targetXRot);
        arm.yRot = Mth.lerp(blend, arm.yRot, targetYRot);
        arm.zRot = Mth.lerp(blend, arm.zRot, targetZRot);
    }
}
