package net.dusmp.phone.mixin.bank;

import net.dusmp.phone.bank.BankRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;

@Pseudo
@Mixin(targets="com.arthou.ducurrency.compat.waystones.DuCurrencyWaystoneRequirement",remap=false)
abstract class WaystonesMixin {
    @WrapMethod(method={"consume","rollback"})
    private void paybroWaystone(Player player, Operation<Void> original) {
        if (player instanceof ServerPlayer serverPlayer)
            BankRuntime.atomic(serverPlayer.server,() -> original.call(player));
        else original.call(player);
    }
}
