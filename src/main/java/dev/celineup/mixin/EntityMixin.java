package dev.celineup.mixin;

import dev.celineup.mc.CamCtl;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Mouse turning: while the camera is taken over, the player's own rotation stays where it was. */
@Mixin(Entity.class)
abstract class EntityMixin {
    @Inject(method = "turn", at = @At("HEAD"), cancellable = true)
    private void celineup$turn(double dx, double dy, CallbackInfo ci) {
        if (CamCtl.onTurn((Entity) (Object) this, dx, dy)) ci.cancel();
    }
}
