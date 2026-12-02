package com.leowong0910.toohardtohandle.client.mixin;

import com.leowong0910.toohardtohandle.client.ChargingState;

import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(AvatarRenderState.class)
public class AvatarRenderStateMixin implements ChargingState {

    @Unique
    private boolean thth$charging;
    @Unique
    private float thth$ratio;

    @Override
    public void thth$setCharging(boolean charging, float ratio) {
        this.thth$charging = charging;
        this.thth$ratio = ratio;
    }

    @Override
    public boolean thth$isCharging() {
        return this.thth$charging;
    }

    @Override
    public float thth$getRatio() {
        return this.thth$ratio;
    }
}
