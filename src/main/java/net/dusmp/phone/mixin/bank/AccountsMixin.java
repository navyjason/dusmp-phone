package net.dusmp.phone.mixin.bank;

import net.dusmp.phone.bank.BankRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.*;
import com.arthou.ducurrency.data.CurrencySavedData.LedgerEntry;
import java.util.*;

@Pseudo
@Mixin(targets="com.arthou.ducurrency.data.CurrencySavedData",remap=false)
abstract class AccountsMixin {
    @Inject(method="getBalance",at=@At("HEAD"),cancellable=true)
    private void paybroBalance(UUID id, CallbackInfoReturnable<Long> out) {
        var ledger = BankRuntime.forData(this);
        if (ledger != null) out.setReturnValue(ledger.balance(id));
    }
    @Inject(method="setBalance",at=@At("HEAD"),cancellable=true)
    private void paybroSetBalance(UUID id, long value, CallbackInfo out) {
        var ledger = BankRuntime.forData(this);
        if (ledger != null) { ledger.setBalance(id,value); out.cancel(); }
    }
    @Inject(method="getKnownPlayerIds",at=@At("HEAD"),cancellable=true)
    private void paybroAccounts(CallbackInfoReturnable<Set<UUID>> out) {
        var ledger = BankRuntime.forData(this);
        if (ledger != null) out.setReturnValue(ledger.knownPlayers());
    }
    @Inject(method="getTransaction",at=@At("HEAD"),cancellable=true)
    private void paybroEntry(UUID id, CallbackInfoReturnable<LedgerEntry> out) {
        var ledger = BankRuntime.forData(this);
        if (ledger != null) out.setReturnValue(BankRuntime.toMod(ledger.find(id)));
    }
    @Inject(method="history",at=@At("HEAD"),cancellable=true)
    private void paybroHistory(UUID id, int offset, int limit, CallbackInfoReturnable<List<LedgerEntry>> out) {
        var ledger = BankRuntime.forData(this);
        if (ledger != null) out.setReturnValue(ledger.history(id,offset,limit).stream().map(BankRuntime::toMod).toList());
    }
    @Inject(method="recordTransfer",at=@At("HEAD"),cancellable=true)
    private void paybroRecord(LedgerEntry entry, CallbackInfo out) {
        var ledger = BankRuntime.forData(this);
        if (ledger != null) { ledger.record(BankRuntime.fromMod(entry)); out.cancel(); }
    }
}
