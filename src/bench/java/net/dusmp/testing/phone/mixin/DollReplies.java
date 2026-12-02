package net.dusmp.testing.phone.mixin;

import net.dusmp.testing.phone.PhoneBenchmark;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="dev.anvilcraft.rg.sd.entity.FakePlayerNetHandler",remap=false)
public abstract class DollReplies {
    @Inject(method="send(Lnet/minecraft/network/protocol/Packet;)V",at=@At("HEAD"),remap=false)
    private void measure(Packet<?> packet,CallbackInfo callback){
        if(packet instanceof ClientboundCustomPayloadPacket payload)PhoneBenchmark.reply(payload.payload());
    }
}
