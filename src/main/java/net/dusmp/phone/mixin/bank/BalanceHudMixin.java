package net.dusmp.phone.mixin.bank;

import net.dusmp.phone.bank.BankRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.server.level.ServerPlayer;

@Pseudo
@Mixin(targets="com.arthou.ducurrency.network.CurrencyNetwork",remap=false)
abstract class BalanceHudMixin {
    @Inject(method="sync",at=@At("HEAD"),cancellable=true)
    private static void paybroRefresh(ServerPlayer player, CallbackInfo out) {
        if (BankRuntime.sync(player)) out.cancel();
    }
}
