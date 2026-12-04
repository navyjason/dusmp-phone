package net.dusmp.phone.bank;

import com.arthou.ducurrency.api.CurrencyBankApi;
import com.arthou.ducurrency.data.CurrencySavedData;
import java.util.UUID;
import net.dusmp.phone.PhoneMod;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(PhoneMod.ID)
@PrefixGameTestTemplate(false)
public class NetworkBankGameTest {
    @GameTest(template="empty",timeoutTicks=600)
    public static void upstreamApiUsesSharedBalances(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var data = CurrencySavedData.get(server);
        var shared = BankRuntime.forData(data);
        test.assertTrue(shared != null,"The shared bank did not bind to the server's real DuCurrency SavedData");
        UUID payer = UUID.randomUUID(), offline = UUID.randomUUID(), transfer = UUID.randomUUID(), shop = UUID.randomUUID();
        test.succeedWhen(() -> {
            try { shared.balance(payer); }
            catch (IllegalStateException pending) { test.fail("Waiting for joined backend: " + pending); }
            data.setBalance(payer,1700);
            var paid = CurrencyBankApi.transfer(server,payer,offline,700,"transfer","probe",transfer);
            test.assertTrue(paid.success() && paid.recipientBalanceCents()==700,"First transfer failed");
            test.assertTrue(CurrencyBankApi.transfer(server,payer,offline,700,"transfer","probe",transfer).equals(paid),"Transfer replay failed");
            test.assertTrue(!CurrencyBankApi.transfer(server,payer,offline,600,"transfer","probe",transfer).success(),"Accepted conflicting replay");
            test.assertTrue(CurrencyBankApi.transfer(server,payer,offline,100,"commerce","shop",shop).success(),"Shop payment failed");
            test.assertTrue(CurrencyBankApi.transfer(server,payer,offline,100,"commerce","shop",shop).error().equals("operation_conflict"),"Shop replay would deliver twice");
            test.assertTrue(CurrencyBankApi.history(server,payer,0,10).size()==2,"Shared history mismatch");
            test.assertTrue(shared.balance(payer)==900 && CurrencyBankApi.balance(server,offline)==800,"Shared debit or offline credit mismatch");
            var snapshot = data.save(new CompoundTag(),server.registryAccess());
            test.assertTrue(snapshot.getList("balances",10).isEmpty(),"DuCurrency wrote into the local world");
        });
    }
}
