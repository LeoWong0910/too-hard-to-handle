package com.leowong0910.toohardtohandle.client;

/**
 * Custom flag carried by AvatarRenderState: is this player currently charging?
 * Written by AvatarChargingMixin, read by PlayerArmPoseMixin.
 */
public interface ChargingState {
    void thth$setCharging(boolean charging, float ratio);

    boolean thth$isCharging();

    float thth$getRatio();
}
