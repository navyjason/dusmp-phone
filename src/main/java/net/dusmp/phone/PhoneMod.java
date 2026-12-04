package net.dusmp.phone;

import net.minecraft.world.item.Item;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

@Mod(PhoneMod.ID)
public final class PhoneMod {
    public static final String ID = "dusmp_phone";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    public static final DeferredItem<Item> PHONE = ITEMS.registerSimpleItem("phone", new Item.Properties().stacksTo(1));
    public PhoneMod(IEventBus bus, Dist dist, net.neoforged.fml.ModContainer container) {
        ITEMS.register(bus);
        bus.addListener(Wire::register);
        HeldPhones.install(NeoForge.EVENT_BUS);
        NeoForge.EVENT_BUS.addListener((ServerStartingEvent e) -> Backend.start());
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.tick.ServerTickEvent.Post e) -> Backend.syncPaybro(e.getServer()));
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> Backend.stop());
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) Backend.forget(player,false);
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.Clone e) -> {
            if (e.getOriginal() instanceof net.minecraft.server.level.ServerPlayer previous) Backend.forget(previous,true);
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.tick.PlayerTickEvent.Post e)->{
            if(e.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)Backend.updateTeam(player);
        });
        if (dist == Dist.CLIENT) {
            container.registerConfig(net.neoforged.fml.config.ModConfig.Type.CLIENT,PhonePreferences.SPEC);
            Handset.install(bus);
        }
    }
}
