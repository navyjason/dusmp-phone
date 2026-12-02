package net.dusmp.testing.phone.mixin;

import net.dusmp.testing.phone.Fixture;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="net.dusmp.networkchat.neo.NetworkChatBridge",remap=false)
public abstract class IsolatedRelay {
    @Inject(method="send",at=@At("HEAD"),cancellable=true)
    private void skipFixturePublication(@Coerce Object action,ServerPlayer player,String text,CallbackInfoReturnable<Boolean> callback){
        if(Fixture.actor(player))callback.setReturnValue(false);
    }
    @Inject(method={"beacon","publishTeam","sendIdentitySnapshot"},at=@At("HEAD"),cancellable=true,require=3)
    private void skipFixtureState(ServerPlayer player,CallbackInfo callback){if(Fixture.actor(player))callback.cancel();}
}
