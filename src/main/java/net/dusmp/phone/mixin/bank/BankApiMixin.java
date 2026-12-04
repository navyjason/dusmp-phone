package net.dusmp.phone.mixin.bank;

import net.dusmp.phone.bank.BankRuntime;
import net.dusmp.phone.bank.NetworkLedger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.arthou.ducurrency.api.CurrencyBankApi.TransferResult;
import net.minecraft.server.MinecraftServer;
import java.util.UUID;

@Pseudo
@Mixin(targets="com.arthou.ducurrency.api.CurrencyBankApi",remap=false)
abstract class BankApiMixin {
    @WrapMethod(method="transfer(Lnet/minecraft/server/MinecraftServer;Ljava/util/UUID;Ljava/util/UUID;JLjava/lang/String;Ljava/lang/String;Ljava/util/UUID;)Lcom/arthou/ducurrency/api/CurrencyBankApi$TransferResult;")
    private static TransferResult paybroTransfer(MinecraftServer server, UUID sender, UUID recipient, long cents, String kind,
                                                 String description, UUID id, Operation<TransferResult> original) {
        try {
            return BankRuntime.atomic(server,() -> {
                var ledger = BankRuntime.forServer(server);
                // The upstream shop delivers stock on success. Its persistent local receipt handles normal retries.
                if (ledger != null && "commerce".equals(kind) && ledger.find(id) != null)
                    return TransferResult.failure("operation_conflict",sender == null ? 0 : ledger.balance(sender));
                return original.call(server,sender,recipient,cents,kind,description,id);
            });
        } catch (NetworkLedger.Unavailable unavailable) {
            return TransferResult.failure("bank_unavailable",0);
        }
    }
}
