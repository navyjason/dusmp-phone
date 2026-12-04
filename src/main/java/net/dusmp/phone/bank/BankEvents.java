package net.dusmp.phone.bank;

import java.nio.file.Files;
import java.nio.file.Path;
import net.dusmp.phone.PhoneMod;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid=PhoneMod.ID, value=Dist.DEDICATED_SERVER)
public final class BankEvents {
    private static boolean enabled;

    @SubscribeEvent public static void start(ServerStartingEvent event) throws Exception {
        Path config = FMLPaths.CONFIGDIR.get().resolve("dusmp-paybro.properties");
        Path marker = event.getServer().getWorldPath(LevelResource.ROOT).resolve("data/dusmp-paybro-shared");
        if (!Files.exists(config) && !Files.exists(marker)) return;
        if (!ModList.get().isLoaded("ducurrency") || !Files.isRegularFile(config))
            throw new IllegalStateException("This world requires shared Paybro config and DuCurrency");
        BankRuntime.start(event.getServer(),config,marker);
        enabled = true;
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        if (enabled) BankRuntime.tick(event.getServer());
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent event) {
        if (enabled) BankRuntime.stop();
        enabled = false;
    }
}
