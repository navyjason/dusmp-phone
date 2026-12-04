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
    record Directory(String revision, JsonObject names) {
        String name(UUID id) { return str(names,id.toString()); }
    }
    record Request(JsonObject body, Directory previous) {}
    private static Directory directory = new Directory("", new JsonObject());
    private PaybroBridge(){}
    static void forget(ServerPlayer player){sessions.remove(player);}
    static void clear(){sessions.clear();directory = new Directory("", new JsonObject());}
    private static String str(JsonObject body,String key){
        return body.has(key) && body.get(key).isJsonPrimitive()?body.get(key).getAsString():"";
    }
    /** Only the enumerated fields cross the server credential boundary. */
    static Request prepare(ServerPlayer player, JsonObject request) {
        String action = str(request,"action");
        var query = new JsonObject();
        switch (action) {
            case "paybro_logout" -> {
                forget(player);
                query.addProperty("success", true);
                return new Request(query, directory);
            }
            case "paybro_status" -> query.addProperty("operation","status");
            case "paybro_login" -> {
                query.addProperty("operation","login");
                query.addProperty("password",str(request,"password"));
            }
            default -> {
                if (sessions.getOrDefault(player,0L) < System.currentTimeMillis()) {
                    var error=failure("dusmp_phone.error.login_required");
                    error.addProperty("loginRequired",true);
                    return new Request(error, directory);
                }
                switch (action) {
                    case "paybro_resolve", "paybro_transfer" -> {
                        query.addProperty("operation",action.equals("paybro_resolve") ? "resolve" : "transfer");
                        query.addProperty("recipientNumber",str(request,"recipientNumber"));
                        if (request.has("recipientId")) query.addProperty("recipientId",str(request,"recipientId"));
                    }
                    case "paybro_profile", "paybro_history", "paybro_shops", "paybro_shop_buy" -> query.addProperty("operation","directory");
                    default -> { return new Request(failure("dusmp_phone.error.action_unavailable"), directory); }
                }
            }
        }
        if (bank() == null) return new Request(failure("dusmp_phone.error.bank_unavailable"), directory);
        query.addProperty("revision", directory.revision());
        return new Request(query, directory);
    }

    static JsonObject complete(ServerPlayer player, JsonObject request, Request prepared, JsonObject remote) {
        if (remote.has("error") || remote.has("needsPassword")) return remote;
        try {
            var names = prepared.previous();
            if (remote.has("labels")) {
                names = new Directory(str(remote,"revision"), remote.getAsJsonObject("labels"));
                if (directory == prepared.previous()) directory = names;
            }
            String action = str(request,"action");
            if (!action.equals("paybro_resolve") && !names.revision().equals(str(remote,"revision")))
                return failure("dusmp_phone.error.bank_unavailable");
            if (action.equals("paybro_login") && !remote.get("authenticated").getAsBoolean())
                return failure("dusmp_phone.error.login_required");
            sessions.put(player,System.currentTimeMillis()+1_800_000);
            return switch(action){
                case "paybro_login", "paybro_profile" -> profile(player,remote,names);
                case "paybro_resolve" -> remote.getAsJsonObject("recipient");
                case "paybro_transfer" -> transfer(player,request,remote,names);
                case "paybro_history" -> history(player,Math.clamp(request.has("offset")?request.get("offset").getAsInt():0,0,1_000_000),3,names);
                case "paybro_shops" -> shops(player,names);
                case "paybro_shop_buy" -> buy(player,request,remote,names);
                default -> failure("dusmp_phone.error.action_unavailable");
            };
        } catch (java.lang.reflect.InvocationTargetException unavailable) {
            return failure("dusmp_phone.error.bank_unavailable");
        } catch (ReflectiveOperationException error) {return failure("dusmp_phone.error.update_bank");}
        catch (RuntimeException error) {return failure("dusmp_phone.error.invalid_data");}
    }
    private static Class<?> bank(){return find("com.arthou.ducurrency.api.CurrencyBankApi");}
    private static long balance(ServerPlayer player)throws ReflectiveOperationException{
        return (long)bank().getMethod("balance",MinecraftServer.class,UUID.class).invoke(null,player.server,player.getUUID());
    }
    private static JsonObject profile(ServerPlayer player,JsonObject remote,Directory names)throws ReflectiveOperationException{
        var result=new JsonObject();result.addProperty("authenticated",true);result.addProperty("id",player.getStringUUID());
        result.addProperty("name",str(remote,"name"));result.addProperty("number",str(remote,"number"));
        result.addProperty("balanceCents",balance(player));
        result.addProperty("commerceAvailable",find("com.arthou.ducommerce.api.CommercePaybroApi")!=null);
        result.add("transactions",history(player,0,3,names).getAsJsonArray("transactions"));
        addDuCardProfile(result,player.getUUID());return result;
    }
    private static JsonObject transfer(ServerPlayer player,JsonObject request,JsonObject remote,Directory names)throws ReflectiveOperationException{
        String text=str(request,"amount");if(!text.matches("[0-9]{1,9}"))return failure("dusmp_phone.error.amount_whole");
        long cents=Math.multiplyExact(Long.parseLong(text),100);
        if(cents<=0)return failure("dusmp_phone.amount_positive");
        UUID target=UUID.fromString(str(remote.getAsJsonObject("recipient"),"recipientId"));
        UUID operation=UUID.fromString(str(request,"paymentId"));
        Object outcome=bank().getMethod("transfer",MinecraftServer.class,UUID.class,UUID.class,long.class,String.class,String.class,UUID.class)
            .invoke(null,player.server,player.getUUID(),target,cents,"transfer","Transferência Paybro",operation);
        boolean success=(boolean)outcome.getClass().getMethod("success").invoke(outcome);
        if(!success)return failure(errorMessage((String)outcome.getClass().getMethod("error").invoke(outcome)));
        var result=profile(player,remote,names);result.addProperty("success",true);result.addProperty("receiptId",operation.toString());return result;
    }
    private static JsonObject history(ServerPlayer player,int offset,int limit,Directory names)throws ReflectiveOperationException{
        Method method=bank().getMethod("history",MinecraftServer.class,UUID.class,int.class,int.class);
        var rows=(List<?>)method.invoke(null,player.server,player.getUUID(),offset,limit);
        var items=new JsonArray();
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
            String name=names.name(other);
            if(name.isEmpty()){var cached=player.server.getProfileCache().get(other);if(cached.isPresent())name=cached.get().getName();}
            item.addProperty("counterparty",name.isEmpty()?"Paybro":name);items.add(item);
        }
        var result=new JsonObject();result.add("transactions",items);result.addProperty("offset",offset);
        result.addProperty("hasMore",!((List<?>)method.invoke(null,player.server,player.getUUID(),offset+limit,1)).isEmpty());
        return result;
    }
    private static JsonObject shops(ServerPlayer player,Directory names)throws ReflectiveOperationException{
        var api=find("com.arthou.ducommerce.api.CommercePaybroApi");
        if(api==null){var result=new JsonObject();result.add("shops",new JsonArray());result.addProperty("available",false);return result;}
        var result=(JsonObject)api.getMethod("shops",ServerPlayer.class).invoke(null,player);result.addProperty("available",true);
        for (var element : result.getAsJsonArray("shops")) {
            var shop = element.getAsJsonObject();
            String label = str(names.names(),str(shop,"ownerId"));
            if (!label.isEmpty()) shop.addProperty("ownerName",label);
        }
        return result;
    }
    private static JsonObject buy(ServerPlayer player,JsonObject request,JsonObject remote,Directory names)throws ReflectiveOperationException{
        var api=find("com.arthou.ducommerce.api.CommercePaybroApi");
        if(api==null)return failure("dusmp_phone.error.no_shops");
        if(!player.level().dimension().location().toString().equals(str(request,"dimension")))return failure("dusmp_phone.error.shop_distance");
        var pos=new BlockPos(request.get("x").getAsInt(),request.get("y").getAsInt(),request.get("z").getAsInt());
        int count=request.get("count").getAsInt();if(count<1 || count>64)return failure("dusmp_phone.error.quantity");
        var result=(JsonObject)api.getMethod("buy",ServerPlayer.class,BlockPos.class,int.class,UUID.class,long.class)
            .invoke(null,player,pos,count,UUID.fromString(str(request,"paymentId")),request.get("priceCents").getAsLong());
        if(!result.has("error") && result.has("success") && result.get("success").getAsBoolean()){
            var updated=profile(player,remote,names);updated.addProperty("success",true);return updated;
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
            case "bank_unavailable"->"dusmp_phone.error.bank_unavailable";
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
