package net.dusmp.phone;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.Optional;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** The offer is the sender's own number, which only the authenticated service can assign. */
final class ContactCards {
    private static final Map<UUID,String> numbers=new HashMap<>();
    private static final Map<UUID,Long> sentAt=new HashMap<>();
    record Offer(UUID recipient) implements CustomPacketPayload {
        static final Type<Offer> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(PhoneMod.ID,"offer_contact"));
        static final StreamCodec<RegistryFriendlyByteBuf,Offer> CODEC=StreamCodec.of((buf,item)->buf.writeUUID(item.recipient),buf->new Offer(buf.readUUID()));
        public Type<Offer> type(){return TYPE;}
    }
    record Card(String name,String number) implements CustomPacketPayload {
        static final Type<Card> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(PhoneMod.ID,"receive_contact"));
        static final StreamCodec<RegistryFriendlyByteBuf,Card> CODEC=StreamCodec.of((buf,item)->{buf.writeUtf(item.name,16);buf.writeUtf(item.number,3);},
                buf->new Card(buf.readUtf(16),buf.readUtf(3)));
        public Type<Card> type(){return TYPE;}
    }
    static void register(RegisterPayloadHandlersEvent event) {
        var registrar=event.registrar("1").optional();
        registrar.playToServer(Offer.TYPE,Offer.CODEC,(offer,ctx)->{
            if(!(ctx.player() instanceof ServerPlayer player))return;
            var target=player.server.getPlayerList().getPlayer(offer.recipient());
            String number=numbers.get(player.getUUID());
            if(number==null || target==null || player==target || target.level()!=player.level()
                    || player.distanceToSqr(target)>25.0 || !player.hasLineOfSight(target))return;
            long time=System.nanoTime();
            Long last=sentAt.get(player.getUUID());
            if(last!=null && time-last<3_000_000_000L)return;
            sentAt.put(player.getUUID(),time);
            PacketDistributor.sendToPlayer(target,new Card(player.getGameProfile().getName(),number));
            player.displayClientMessage(net.minecraft.network.chat.Component.literal("Contact card offered"),true);
        });
        registrar.playToClient(Card.TYPE,Card.CODEC,(card,ctx)->Handset.receiveCard(card));
    }
    static void cache(UUID player,String number){if(number.matches("[0-9]{3}"))numbers.put(player,number);}
    static String ensure(UUID player){
        return numbers.computeIfAbsent(player,id -> {
            int candidate=Math.floorMod(id.hashCode(),1000);
            for(int i=0;i<1000;i++){
                String value=String.format("%03d",(candidate+i)%1000);
                if(!numbers.containsValue(value))return value;
            }
            return "";
        });
    }
    static String numberOf(UUID player){return numbers.getOrDefault(player,"");}
    static Optional<UUID> playerFor(String number){
        return numbers.entrySet().stream().filter(entry->entry.getValue().equals(number)).map(Map.Entry::getKey).findFirst();
    }
    static void forget(UUID player){numbers.remove(player);sentAt.remove(player);}
    static void clear(){numbers.clear();sentAt.clear();}
}
