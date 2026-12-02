package me.guivnf.mods.hats.verification;

import me.guivnf.mods.hats.client.render.HatRenderTypes;
import me.guivnf.mods.hats.client.render.HatTextureManager;
import me.guivnf.mods.hats.common.hat.HatRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Optional native client probe. Kept out of both distribution JARs. */
@EventBusSubscriber(modid = "hats", value = Dist.CLIENT)
public final class TextureCacheCheck {
    private static boolean done;

    @SubscribeEvent
    public static void verify(ClientTickEvent.Post event) {
        Minecraft client = Minecraft.getInstance();
        if (done || !(client.screen instanceof TitleScreen) || client.getOverlay() != null) return;
        done = true;
        var hat = HatRegistry.getAll().stream().filter(d -> !d.isAccessory() && d.textureBytes != null).findFirst().orElseThrow();
        var part = hat.asHatPart(1);
        var base = HatTextureManager.getTexture(hat, part);
        ResourceLocation[] variants = new ResourceLocation[280];
        for (int i = 0; i < variants.length; i++) {
            part.hsb[0] = (i + 1) / 281f;
            variants[i] = HatTextureManager.getTexture(hat, part);
            HatRenderTypes.hatTranslucent(variants[i]);
        }
        // Keep the first texture hot; the next 24 must be evicted instead.
        part.hsb[0] = 1 / 281f;
        if (!variants[0].equals(HatTextureManager.getTexture(hat, part))) throw new AssertionError("Variant cache missed");
        HatTextureManager.trimVariants();
        var manager = client.getTextureManager();
        if (manager.getTexture(base, null) == null) throw new AssertionError("Base texture was evicted");
        for (int i = 0; i < variants.length; i++) {
            boolean expected = i == 0 || i > 24;
            if ((manager.getTexture(variants[i], null) != null) != expected) throw new AssertionError("Bad LRU result at " + i);
        }
        HatTextureManager.clearAll();
        if (manager.getTexture(base, null) != null || manager.getTexture(variants[0], null) != null) throw new AssertionError("Texture remained loaded");
        System.out.println("HATS_TEXTURE_CHECK_PASS 280 native HSB textures, 256 retained by LRU, base preserved, all released on clear");
        client.stop();
    }
}
