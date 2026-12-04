package net.dusmp.phone.mixin.bank;

import net.dusmp.phone.bank.BankRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import java.util.Collection;

@Pseudo
@Mixin(targets="com.arthou.ducurrency.command.CurrencyCommands",remap=false)
abstract class CommandsMixin {
    @WrapMethod(method={"setBalance","addBalance","removeBalance","pix","pay"})
    private static int paybroCommand(CommandSourceStack source, ServerPlayer player, String amount, Operation<Integer> original) {
        return BankRuntime.atomic(source.getServer(),() -> original.call(source,player,amount));
    }
    @WrapMethod(method={"globalPay","globalRemove"})
    private static int paybroGlobal(CommandSourceStack source, String amount, Operation<Integer> original) {
        return BankRuntime.atomic(source.getServer(),() -> original.call(source,amount));
    }
    @WrapMethod(method="removeBalances")
    private static int paybroRemove(CommandSourceStack source, Collection<ServerPlayer> players, String amount, Operation<Integer> original) {
        return BankRuntime.atomic(source.getServer(),() -> original.call(source,players,amount));
    }
}
