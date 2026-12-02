package net.dusmp.phone;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Supplement the nine vanilla slots without mutating inventory stacks or their saved order. */
final class HeldPhones {
    private static final Map<UUID,Integer> selected=new HashMap<>();
    private static final Map<UUID,Set<ServerPlayer>> tracking=new HashMap<>();
    record Select(int slot) implements CustomPacketPayload {
        static final Type<Select> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(PhoneMod.ID,"select_handset"));
        static final StreamCodec<RegistryFriendlyByteBuf,Select> CODEC=StreamCodec.of((buf,p)->buf.writeByte(p.slot),buf->new Select(buf.readByte()));
        public Type<Select> type(){return TYPE;}
    }
    record Visible(UUID wearer,boolean equipped) implements CustomPacketPayload {
        static final Type<Visible> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(PhoneMod.ID,"held_handset"));
        static final StreamCodec<RegistryFriendlyByteBuf,Visible> CODEC=StreamCodec.of((buf,p)->{buf.writeUUID(p.wearer);buf.writeBoolean(p.equipped);},buf->new Visible(buf.readUUID(),buf.readBoolean()));
        public Type<Visible> type(){return TYPE;}
    }
    static void register(RegisterPayloadHandlersEvent event){
        var channel=event.registrar("1").optional();
        channel.playToServer(Select.TYPE,Select.CODEC,(p,ctx)->{
            if(ctx.player() instanceof ServerPlayer player && (p.slot==-1 || p.slot>=0 && p.slot<9 && player.getInventory().selected==p.slot))
                change(player,p.slot);
        });
        channel.playToClient(Visible.TYPE,Visible.CODEC,(p,ctx)->Handset.shown(p.wearer,p.equipped));
    }
    static boolean equipped(ServerPlayer player){return selected.getOrDefault(player.getUUID(),-1)==player.getInventory().selected;}
    private static void send(ServerPlayer observer,Visible state){
        if(observer.connection.hasChannel(Visible.TYPE))PacketDistributor.sendToPlayer(observer,state);
    }
    private static void change(ServerPlayer p,int slot){
        Integer prior=slot<0?selected.remove(p.getUUID()):selected.put(p.getUUID(),slot);
        if((prior!=null)==(slot>=0))return;
        var update=new Visible(p.getUUID(),slot>=0);
        for(var observer:tracking.getOrDefault(p.getUUID(),Set.of()))send(observer,update);
        if(slot>=0 && p.isUsingItem())p.stopUsingItem();
    }
    static void install(IEventBus bus){
        bus.addListener((PlayerEvent.StartTracking e)->{
            if(e.getEntity() instanceof ServerPlayer observer && e.getTarget() instanceof ServerPlayer wearer && observer.connection.hasChannel(Visible.TYPE)){
                tracking.computeIfAbsent(wearer.getUUID(),ignored->new HashSet<>()).add(observer);
                if(equipped(wearer))send(observer,new Visible(wearer.getUUID(),true));
            }
        });
        bus.addListener((PlayerEvent.StopTracking e)->{
            if(e.getEntity() instanceof ServerPlayer observer && e.getTarget() instanceof ServerPlayer wearer){
                var watchers=tracking.get(wearer.getUUID());
                if(watchers!=null && watchers.remove(observer)){
                    if(watchers.isEmpty())tracking.remove(wearer.getUUID());
                    if(selected.containsKey(wearer.getUUID()))send(observer,new Visible(wearer.getUUID(),false));
                }
            }
        });
        bus.addListener((PlayerTickEvent.Post e)->{
            if(e.getEntity() instanceof ServerPlayer p && selected.containsKey(p.getUUID()) && !equipped(p))change(p,-1);
        });
        bus.addListener((PlayerEvent.PlayerLoggedOutEvent e)->{
            if(e.getEntity() instanceof ServerPlayer p){
                change(p,-1);tracking.remove(p.getUUID());
                tracking.values().removeIf(observers->{observers.remove(p);return observers.isEmpty();});
            }
        });
        bus.addListener((PlayerEvent.Clone e)->{if(e.getOriginal() instanceof ServerPlayer p)change(p,-1);});
        bus.addListener((ServerStoppedEvent e)->{selected.clear();tracking.clear();});
    }
}
