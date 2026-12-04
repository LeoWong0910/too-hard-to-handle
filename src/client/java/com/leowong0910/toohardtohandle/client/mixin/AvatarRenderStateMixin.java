package com.leowong0910.toohardtohandle.client.mixin;

import com.leowong0910.toohardtohandle.client.ChargingState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(AvatarRenderState.class)
public class AvatarRenderStateMixin implements ChargingState {

    @Unique
    private float thth$blend;
    @Unique
    private float thth$ratio;
    @Unique
    private boolean thth$leftHanded;

    @Override
    public void thth$setCharging(float blend, float ratio, boolean leftHanded) {
        this.thth$blend = blend;
        this.thth$ratio = ratio;
        this.thth$leftHanded = leftHanded;
    }

    @Override
    public float thth$getBlend() {
        return this.thth$blend;
    }

    @Override
    public float thth$getRatio() {
        return this.thth$ratio;
    }

    @Override
    public boolean thth$isLeftHanded() {
        return this.thth$leftHanded;
    }
}
