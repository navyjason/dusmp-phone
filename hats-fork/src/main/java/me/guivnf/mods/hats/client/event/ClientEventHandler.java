// Hats Renewed, modified for DuSMP on 2 December 2026. See NOTICE and COPYING.LESSER.
package me.guivnf.mods.hats.client.event;

import dev.architectury.event.events.client.ClientPlayerEvent;
import dev.architectury.event.events.client.ClientTickEvent;
import dev.architectury.registry.client.keymappings.KeyMappingRegistry;
import me.guivnf.mods.hats.client.cache.ClientHatCache;
import me.guivnf.mods.hats.client.DuOsHats;
import me.guivnf.mods.hats.client.render.HatTextureManager;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

public class ClientEventHandler
{
    public static KeyMapping KEY_OPEN_HATS;

    public static void register()
    {
        KEY_OPEN_HATS = new KeyMapping("key.hats.open_menu", GLFW.GLFW_KEY_H, "key.categories.hats");
        KeyMappingRegistry.register(KEY_OPEN_HATS);

        ClientTickEvent.CLIENT_PRE.register(ClientEventHandler::onClientTick);
        ClientTickEvent.CLIENT_POST.register(client -> HatTextureManager.trimVariants());
        ClientPlayerEvent.CLIENT_PLAYER_QUIT.register(player -> onDisconnect());
    }

    private static void onClientTick(Minecraft mc)
    {
        if (KEY_OPEN_HATS.consumeClick() && mc.screen == null) {
            DuOsHats.open();
        }
    }

    private static void onDisconnect()
    {
        DuOsHats.selectLauncher(null);
        ClientHatCache.clear();
        HatTextureManager.clearAll();
        me.guivnf.mods.hats.client.trade.ClientTradeState.reset();
    }
}
