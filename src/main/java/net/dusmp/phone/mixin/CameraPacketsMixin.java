package net.dusmp.phone.mixin;

import me.chrr.camerapture.Camerapture;
import me.chrr.camerapture.net.serverbound.RequestDownloadPacket;
import net.dusmp.phone.NetworkPictures;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Both shutters now upload to Gallery. Physical prints, albums and frames retain the Camerapture wire format. */
@Mixin(value = Camerapture.class, remap = false)
abstract class CameraPacketsMixin {
    @Inject(method = "registerPacketHandlers", at = @At("HEAD"), cancellable = true)
    private static void registerSharedGallery(CallbackInfo ci) {
        Camerapture.NETWORK.onReceiveFromClient(RequestDownloadPacket.class,
                (packet, player) -> NetworkPictures.download(player, packet.uuid()));
        ci.cancel();
    }
}
