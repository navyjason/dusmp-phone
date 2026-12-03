package net.dusmp.phone;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Server-owned Paybro credentials and stable account directory, separate from phone preferences. */
final class PaybroAccounts extends SavedData {
    private static final Factory<PaybroAccounts> FACTORY=new Factory<>(PaybroAccounts::new,PaybroAccounts::load);
    private static final SecureRandom RANDOM=new SecureRandom();
    private final Map<UUID,Account> accounts=new HashMap<>();
    private static final class Account {
        String name,number;byte[] salt=new byte[0],hash=new byte[0];
        Account(String name,String number){this.name=name;this.number=number;}
    }
    static PaybroAccounts get(MinecraftServer server){return server.overworld().getDataStorage().computeIfAbsent(FACTORY,"dusmp_paybro_accounts");}
    String ensure(UUID id,String name,String preferred){
        var existing=accounts.get(id);
        if(existing!=null){if(!existing.name.equals(name)){existing.name=name;setDirty();}return existing.number;}
        String number=preferred.matches("[0-9]{3}") && find(preferred).isEmpty()?preferred:"";
        for(int i=0;number.isEmpty() && i<1000;i++){
            String candidate=String.format(Locale.ROOT,"%03d",Math.floorMod(id.hashCode()+i,1000));
            if(find(candidate).isEmpty())number=candidate;
        }
        if(number.isEmpty())throw new IllegalStateException("Paybro account directory is full");
        accounts.put(id,new Account(name,number));setDirty();return number;
    }
    String number(UUID id){var account=accounts.get(id);return account==null?"":account.number;}
    String name(UUID id){var account=accounts.get(id);return account==null?"":account.name;}
    Optional<UUID> find(String query){
        return accounts.entrySet().stream().filter(e->e.getValue().number.equals(query)
                || e.getValue().name.equalsIgnoreCase(query) || e.getKey().toString().equals(query)).map(Map.Entry::getKey).findFirst();
    }
    boolean hasPassword(UUID id){var account=accounts.get(id);return account!=null && account.hash.length>0;}
    boolean login(UUID id,String password){
        var account=accounts.get(id);
        if(account==null || password.length()<4 || password.length()>64)return false;
        if(account.hash.length==0){account.salt=new byte[16];RANDOM.nextBytes(account.salt);account.hash=derive(password,account.salt);setDirty();return true;}
        return MessageDigest.isEqual(account.hash,derive(password,account.salt));
    }
    private static byte[] derive(String password,byte[] salt){
        var spec=new PBEKeySpec(password.toCharArray(),salt,120_000,256);
        try{return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();}
        catch(java.security.GeneralSecurityException error){throw new IllegalStateException(error);}
        finally{spec.clearPassword();}
    }
    private static PaybroAccounts load(CompoundTag tag,HolderLookup.Provider lookup){
        var data=new PaybroAccounts();var rows=tag.getList("accounts",Tag.TAG_COMPOUND);
        for(int i=0;i<rows.size();i++){
            var row=rows.getCompound(i);if(!row.hasUUID("id"))continue;
            String number=row.getString("number");if(!number.matches("[0-9]{3}"))continue;
            var account=new Account(row.getString("name"),number);
            account.salt=row.getByteArray("salt");account.hash=row.getByteArray("hash");
            data.accounts.put(row.getUUID("id"),account);
        }
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider lookup){
        var rows=new ListTag();accounts.forEach((id,account)->{
            var row=new CompoundTag();row.putUUID("id",id);row.putString("name",account.name);row.putString("number",account.number);
            row.putByteArray("salt",account.salt);row.putByteArray("hash",account.hash);rows.add(row);
        });tag.put("accounts",rows);return tag;
    }
}
