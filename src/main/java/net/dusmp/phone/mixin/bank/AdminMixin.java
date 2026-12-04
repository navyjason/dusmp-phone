package net.dusmp.phone.mixin.bank;

import net.dusmp.phone.bank.BankRuntime;
import net.dusmp.phone.bank.NetworkLedger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.arthou.ducurrency.network.ServerboundAdminActionPayload;
import net.minecraft.server.level.ServerPlayer;

@Pseudo
@Mixin(targets="com.arthou.ducurrency.server.AdminPanelService",remap=false)
abstract class AdminMixin {
    @WrapMethod(method="apply")
    private static void paybroAdmin(ServerPlayer player, ServerboundAdminActionPayload request, Operation<Void> original) {
        try { BankRuntime.atomic(player.server,() -> original.call(player,request)); }
        catch (NetworkLedger.Unavailable unavailable) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("dusmp_phone.error.bank_unavailable"));
        }
    }
    @WrapMethod(method="open")
    private static void paybroOpenAdmin(ServerPlayer player, Operation<Void> original) {
        try { original.call(player); }
        catch (NetworkLedger.Unavailable unavailable) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("dusmp_phone.error.bank_unavailable"));
        }
    }
}
