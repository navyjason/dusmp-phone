package net.dusmp.testing.phone.mixin;

import net.dusmp.testing.phone.Fixture;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerList.class)
public abstract class IsolatedPresence {
    @Inject(method="placeNewPlayer",at=@At("HEAD"))
    private void rememberFixture(Connection connection,ServerPlayer player,CommonListenerCookie cookie,CallbackInfo callback){Fixture.register(player);}
    @Inject(method="broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V",at=@At("HEAD"),cancellable=true)
    private void skipFixtureNotice(Component component,boolean overlay,CallbackInfo callback){if(Fixture.notice(component))callback.cancel();}
}
