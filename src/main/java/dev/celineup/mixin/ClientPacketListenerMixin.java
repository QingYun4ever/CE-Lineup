package dev.celineup.mixin;

import dev.celineup.CeLineup;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hooks after the handlers ran on the client thread (on the netty thread they throw before returning). */
@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerMixin {
    @Inject(method = "handleAddEntity", at = @At("RETURN"))
    private void celineup$add(ClientboundAddEntityPacket p, CallbackInfo ci) { CeLineup.onAdd(p.getId()); }

    @Inject(method = "handleEntityPositionSync", at = @At("RETURN"))
    private void celineup$sync(ClientboundEntityPositionSyncPacket p, CallbackInfo ci) { CeLineup.onMove(p.id()); }

    @Inject(method = "handleTeleportEntity", at = @At("RETURN"))
    private void celineup$teleport(ClientboundTeleportEntityPacket p, CallbackInfo ci) { CeLineup.onMove(p.id()); }

    @Inject(method = "handleRemoveEntities", at = @At("RETURN"))
    private void celineup$remove(ClientboundRemoveEntitiesPacket p, CallbackInfo ci) {
        //#if MC >= 26.3
        p.entityIds().forEach(CeLineup::onRemove);
        //#else
        p.getEntityIds().forEach(CeLineup::onRemove);
        //#endif
    }
}
