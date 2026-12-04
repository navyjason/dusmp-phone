package net.dusmp.phone;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.util.*;
import java.util.concurrent.*;
import java.net.URI;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.minecraft.server.level.ServerPlayer;

/** Own documents stay private. Sharing requests obtain the same filtered projection contacts see. */
final class IdentityBridge {
    private static final int SHOWN_CARD_LIMIT=65535;
    private static final Map<ServerPlayer,Long> lastShow=Backend.perEntity();
    record ShownCard(String json) implements CustomPacketPayload {
        static final Type<ShownCard> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(PhoneMod.ID,"shown_id"));
        static final StreamCodec<RegistryFriendlyByteBuf,ShownCard> CODEC=StreamCodec.of(
                (buf,item)->buf.writeUtf(item.json,SHOWN_CARD_LIMIT),buf->new ShownCard(buf.readUtf(SHOWN_CARD_LIMIT)));
        public Type<ShownCard> type(){return TYPE;}
    }
    static void register(RegisterPayloadHandlersEvent event){
        event.registrar("1").optional().playToClient(ShownCard.TYPE,ShownCard.CODEC,(card,ctx)->IdentityScreen.offered(card.json()));
    }
    private static boolean canShow(ServerPlayer owner,ServerPlayer other){
        return other!=null && other!=owner && other.level()==owner.level() && owner.distanceToSqr(other)<=25
                && owner.hasLineOfSight(other) && other.connection.hasChannel(ShownCard.TYPE);
    }
    private static void reply(ServerPlayer viewer,UUID request,String key){
        Wire.reply(viewer,request,key==null?"{}":Backend.failure("dusmp_phone."+key).toString());
    }
    static void show(ServerPlayer owner,UUID request,JsonObject intent,URI endpoint,String bearer,Executor io){
        var server=owner.server;
        ServerPlayer other=null;
        if(intent.has("target")){
            try{other=server.getPlayerList().getPlayer(UUID.fromString(intent.get("target").getAsString()));}
            catch(RuntimeException ignored){}
        }
        if(!canShow(owner,other)){reply(owner,request,"id_aim");return;}
        long now=System.nanoTime();
        if(now-lastShow.getOrDefault(owner,now-3_000_000_000L)<3_000_000_000L){reply(owner,request,"id_wait");return;}
        if(endpoint==null){reply(owner,request,"id_unavailable");return;}
        UUID actor=owner.getUUID();
        String account=owner.getGameProfile().getName();
        var recipient=other;
        var query=new JsonObject();query.addProperty("action","contact_id");query.addProperty("target",actor.toString());
        lastShow.put(owner,now);
        try{
            io.execute(()->{
                JsonObject card;
                try{card=Backend.postActor(endpoint,bearer,query,actor,account);}
                catch(Exception unavailable){card=new JsonObject();}
                var snapshot=card;
                server.execute(()->{
                    if(server.getPlayerList().getPlayer(actor)!=owner)return;
                    if(server.getPlayerList().getPlayer(recipient.getUUID())!=recipient || !canShow(owner,recipient)){reply(owner,request,"id_aim");return;}
                    if(!snapshot.has("complete") || !snapshot.get("complete").getAsBoolean()){reply(owner,request,"id_public_unavailable");return;}
                    String payload=snapshot.toString();
                    if(payload.length()>SHOWN_CARD_LIMIT){reply(owner,request,"id_public_unavailable");return;}
                    PacketDistributor.sendToPlayer(recipient,new ShownCard(payload));reply(owner,request,null);
                });
            });
        }catch(RejectedExecutionException full){reply(owner,request,"id_wait");}
    }
    static JsonObject document(ServerPlayer player){
        var result=new JsonObject();
        try{
            var api=Class.forName("com.arthou.ducard.api.DuCardProfiles");
            Object value=api.getMethod("ownDocument",ServerPlayer.class).invoke(null,player);
            result.addProperty("available",true);
            if(value instanceof Optional<?> profile && profile.isPresent()){
                result.add("profile",new Gson().toJsonTree(profile.get()));result.addProperty("complete",true);
            }else result.addProperty("complete",false);
        }catch(ClassNotFoundException absent){result.addProperty("available",false);}
        catch(ReflectiveOperationException error){result.addProperty("error","dusmp_phone.error.update_id");}
        return result;
    }
}
