package net.dusmp.phone;

import com.google.gson.*;
import java.lang.reflect.Method;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Banking and shop requests run on the server tick thread with the actual player as actor. */
final class PaybroBridge {
    private static final Map<ServerPlayer,Long> sessions=Backend.perEntity();
    private static final Map<ServerPlayer,Integer> failures=Backend.perEntity();
    private static final Map<ServerPlayer,Long> blockedUntil=Backend.perEntity();
    private PaybroBridge(){}
    static void forget(ServerPlayer player){sessions.remove(player);failures.remove(player);blockedUntil.remove(player);}
    static void clear(){sessions.clear();failures.clear();blockedUntil.clear();}
    private static String str(JsonObject body,String key){
        return body.has(key) && body.get(key).isJsonPrimitive()?body.get(key).getAsString():"";
    }
    static JsonObject handle(ServerPlayer player,JsonObject request){
        try{
            if(find("com.arthou.ducurrency.api.CurrencyBankApi")==null)return failure("dusmp_phone.error.bank_unavailable");
            var directory=PaybroAccounts.get(player.server);
            directory.ensure(player.getUUID(),player.getGameProfile().getName(),ContactCards.numberOf(player.getUUID()));
            String action=str(request,"action");
            if(action.equals("paybro_status")){
                var result=new JsonObject();result.addProperty("needsPassword",!directory.hasPassword(player.getUUID()));return result;
            }
            if(action.equals("paybro_logout")){forget(player);var result=new JsonObject();result.addProperty("success",true);return result;}
            if(action.equals("paybro_login")){
                long now=System.currentTimeMillis();
                if(blockedUntil.getOrDefault(player,0L)>now)return failure("dusmp_phone.error.login_wait");
                if(!directory.login(player.getUUID(),str(request,"password"))){
                    int count=failures.merge(player,1,Integer::sum);
                    if(count>=5){blockedUntil.put(player,now+30_000);failures.remove(player);}
                    return failure("dusmp_phone.error.password_wrong");
                }
                failures.remove(player);sessions.put(player,now+1_800_000);
                return profile(player);
            }
            if(sessions.getOrDefault(player,0L)<System.currentTimeMillis()){
                var error=failure("dusmp_phone.error.login_required");error.addProperty("loginRequired",true);return error;
            }
            sessions.put(player,System.currentTimeMillis()+1_800_000);
            return switch(action){
                case "paybro_profile"->profile(player);
                case "paybro_resolve"->resolve(player,request);
                case "paybro_transfer"->transfer(player,request);
                case "paybro_history"->history(player,Math.clamp(request.has("offset")?request.get("offset").getAsInt():0,0,1_000_000),3);
                case "paybro_shops"->shops(player);
                case "paybro_shop_buy"->buy(player,request);
                default->failure("dusmp_phone.error.action_unavailable");
            };
        }catch(ReflectiveOperationException error){return failure("dusmp_phone.error.update_bank");}
        catch(RuntimeException error){return failure("dusmp_phone.error.invalid_data");}
    }
    private static Class<?> bank(){return find("com.arthou.ducurrency.api.CurrencyBankApi");}
    private static long balance(ServerPlayer player)throws ReflectiveOperationException{
        return (long)bank().getMethod("balance",MinecraftServer.class,UUID.class).invoke(null,player.server,player.getUUID());
    }
    private static JsonObject profile(ServerPlayer player)throws ReflectiveOperationException{
        var directory=PaybroAccounts.get(player.server);
        var result=new JsonObject();result.addProperty("authenticated",true);result.addProperty("id",player.getStringUUID());
        result.addProperty("name",player.getGameProfile().getName());result.addProperty("number",directory.number(player.getUUID()));
        result.addProperty("balanceCents",balance(player));
        result.addProperty("commerceAvailable",find("com.arthou.ducommerce.api.CommercePaybroApi")!=null);
        result.add("transactions",history(player,0,3).getAsJsonArray("transactions"));
        addDuCardProfile(result,player.getUUID());return result;
    }
    private static Optional<UUID> recipient(ServerPlayer player,String query){
        var directory=PaybroAccounts.get(player.server);
        for(var online:player.server.getPlayerList().getPlayers())
            directory.ensure(online.getUUID(),online.getGameProfile().getName(),ContactCards.numberOf(online.getUUID()));
        var known=directory.find(query);
        if(known.isPresent())return known;
        var cached=ContactCards.playerFor(query);
        if(cached.isPresent()){
            var profile=player.server.getProfileCache().get(cached.get());
            if(profile.isPresent())directory.ensure(cached.get(),profile.get().getName(),query);
        }
        return directory.find(query);
    }
    private static JsonObject resolve(ServerPlayer player,JsonObject request){
        var target=recipient(player,str(request,"recipientNumber"));
        if(target.isEmpty())return failure("dusmp_phone.error.recipient_missing");
        if(target.get().equals(player.getUUID()))return failure("dusmp_phone.error.recipient_self");
        var directory=PaybroAccounts.get(player.server);
        var result=new JsonObject();result.addProperty("recipientId",target.get().toString());
        result.addProperty("name",directory.name(target.get()));result.addProperty("number",directory.number(target.get()));return result;
    }
    private static JsonObject transfer(ServerPlayer player,JsonObject request)throws ReflectiveOperationException{
        String text=str(request,"amount");if(!text.matches("[0-9]{1,9}"))return failure("dusmp_phone.error.amount_whole");
        long cents=Math.multiplyExact(Long.parseLong(text),100);
        if(cents<=0)return failure("dusmp_phone.amount_positive");
        var target=recipient(player,str(request,"recipientNumber"));
        if(target.isEmpty())return failure("dusmp_phone.error.recipient_missing");
        UUID operation=UUID.fromString(str(request,"paymentId"));
        Object outcome=bank().getMethod("transfer",MinecraftServer.class,UUID.class,UUID.class,long.class,String.class,String.class,UUID.class)
            .invoke(null,player.server,player.getUUID(),target.get(),cents,"transfer","Transferência Paybro",operation);
        boolean success=(boolean)outcome.getClass().getMethod("success").invoke(outcome);
        if(!success)return failure(errorMessage((String)outcome.getClass().getMethod("error").invoke(outcome)));
        var result=profile(player);result.addProperty("success",true);result.addProperty("receiptId",operation.toString());return result;
    }
    private static JsonObject history(ServerPlayer player,int offset,int limit)throws ReflectiveOperationException{
        Method method=bank().getMethod("history",MinecraftServer.class,UUID.class,int.class,int.class);
        var rows=(List<?>)method.invoke(null,player.server,player.getUUID(),offset,limit);
        var directory=PaybroAccounts.get(player.server);var items=new JsonArray();
        for(Object row:rows){
            var type=row.getClass();var item=new JsonObject();
            UUID sender=(UUID)type.getMethod("sender").invoke(row),recipient=(UUID)type.getMethod("recipient").invoke(row);
            boolean outgoing=sender.equals(player.getUUID());UUID other=outgoing?recipient:sender;
            item.addProperty("id",type.getMethod("id").invoke(row).toString());
            item.addProperty("timestamp",(long)type.getMethod("timestamp").invoke(row));
            item.addProperty("amountCents",(long)type.getMethod("amountCents").invoke(row));
            item.addProperty("kind",type.getMethod("kind").invoke(row).toString());
            item.addProperty("description",type.getMethod("description").invoke(row).toString());
            item.addProperty("outgoing",outgoing);item.addProperty("counterpartyId",other.toString());
            String name=directory.name(other);
            if(name.isEmpty()){var cached=player.server.getProfileCache().get(other);if(cached.isPresent())name=cached.get().getName();}
            item.addProperty("counterparty",name.isEmpty()?"Paybro":name);items.add(item);
        }
        var result=new JsonObject();result.add("transactions",items);result.addProperty("offset",offset);
        result.addProperty("hasMore",!((List<?>)method.invoke(null,player.server,player.getUUID(),offset+limit,1)).isEmpty());
        return result;
    }
    private static JsonObject shops(ServerPlayer player)throws ReflectiveOperationException{
        var api=find("com.arthou.ducommerce.api.CommercePaybroApi");
        if(api==null){var result=new JsonObject();result.add("shops",new JsonArray());result.addProperty("available",false);return result;}
        var result=(JsonObject)api.getMethod("shops",ServerPlayer.class).invoke(null,player);result.addProperty("available",true);return result;
    }
    private static JsonObject buy(ServerPlayer player,JsonObject request)throws ReflectiveOperationException{
        var api=find("com.arthou.ducommerce.api.CommercePaybroApi");
        if(api==null)return failure("dusmp_phone.error.no_shops");
        if(!player.level().dimension().location().toString().equals(str(request,"dimension")))return failure("dusmp_phone.error.shop_distance");
        var pos=new BlockPos(request.get("x").getAsInt(),request.get("y").getAsInt(),request.get("z").getAsInt());
        int count=request.get("count").getAsInt();if(count<1 || count>64)return failure("dusmp_phone.error.quantity");
        var result=(JsonObject)api.getMethod("buy",ServerPlayer.class,BlockPos.class,int.class,UUID.class,long.class)
            .invoke(null,player,pos,count,UUID.fromString(str(request,"paymentId")),request.get("priceCents").getAsLong());
        if(!result.has("error") && result.has("success") && result.get("success").getAsBoolean()){
            var updated=profile(player);updated.addProperty("success",true);return updated;
        }
        return result.has("error")?failure(errorMessage(str(result,"error"))):result;
    }
    private static void addDuCardProfile(JsonObject result,UUID player){
        try{
            var profiles=find("com.arthou.ducard.api.DuCardProfiles");if(profiles==null)return;
            Object optional=profiles.getMethod("nationality",UUID.class).invoke(null,player);
            if(optional instanceof Optional<?> value && value.isPresent())result.addProperty("nationality",value.get().toString());
        }catch(ReflectiveOperationException ignored){}
    }
    private static Class<?> find(String name){
        try{return Class.forName(name,false,PaybroBridge.class.getClassLoader());}catch(ClassNotFoundException absent){return null;}
    }
    private static String errorMessage(String error){
        return switch(error){
            case "insufficient_balance"->"dusmp_phone.error.insufficient_balance";
            case "invalid_recipient"->"dusmp_phone.error.recipient_self";
            case "invalid_amount"->"dusmp_phone.error.amount";
            case "operation_conflict"->"dusmp_phone.error.operation_conflict";
            case "out_of_stock"->"dusmp_phone.error.stock";
            case "inventory_full"->"dusmp_phone.error.inventory";
            case "price_changed"->"dusmp_phone.error.price_changed";
            case "shop_unavailable"->"dusmp_phone.error.shop_distance";
            case "not_configured"->"dusmp_phone.error.not_configured";
            case "owner_buy_denied"->"dusmp_phone.error.own_shop";
            case "invalid_price"->"dusmp_phone.error.price";
            case "amount_too_large"->"dusmp_phone.error.seller_full";
            case "invalid_request"->"dusmp_phone.error.quantity_valid";
            default->"dusmp_phone.error.payment_declined";
        };
    }
    private static JsonObject failure(String message){var result=new JsonObject();result.addProperty("error",message);return result;}
}
