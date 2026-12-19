package dev.celineup.mixin;

import dev.celineup.mc.CamCtl;
import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Free look and grenade view: moves the camera after vanilla put it on the player (before culling uses it). */
@Mixin(Camera.class)
abstract class CameraMixin {
    @Shadow private boolean detached;

    @Shadow protected abstract void setRotation(float yRot, float xRot);

    @Shadow protected abstract void setPosition(Vec3 pos);

    //#if MC >= 26.1
    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    //#else
    @Inject(method = "setup", at = @At("TAIL"))
    //#endif
    private void celineup$view(CallbackInfo ci) {
        CamCtl.View v = CamCtl.view(detached);
        if (v == null) return;
        setRotation(v.yaw(), v.pitch());
        setPosition(new Vec3(v.pos().x(), v.pos().y(), v.pos().z()));
        if (v.detached()) detached = true;
    }
}
