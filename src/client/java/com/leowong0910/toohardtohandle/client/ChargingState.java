package com.leowong0910.toohardtohandle.client;

/**
 * Custom charging state carried by AvatarRenderState.
 * Written by AvatarChargingMixin, read by PlayerArmPoseMixin.
 */
public interface ChargingState {
    void thth$setCharging(float blend, float ratio, boolean leftHanded);

    float thth$getBlend();

    float thth$getRatio();

    boolean thth$isLeftHanded();
}
