package dev.celineup.mixin;

import dev.celineup.mc.CamCtl;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Free camera: the movement keys fly the camera; the player gets no input and stands still. */
@Mixin(KeyboardInput.class)
abstract class KeyboardInputMixin extends ClientInput {
    @Inject(method = "tick", at = @At("TAIL"))
    private void celineup$freecam(CallbackInfo ci) {
        if (!CamCtl.takesMovement()) return;
        CamCtl.feed(this.keyPresses);
        this.keyPresses = Input.EMPTY;
        this.moveVector = Vec2.ZERO;
    }
}
