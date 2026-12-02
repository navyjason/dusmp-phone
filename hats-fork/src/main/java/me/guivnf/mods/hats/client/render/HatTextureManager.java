// Hats Renewed, modified for DuSMP on 2 December 2026. See NOTICE and COPYING.LESSER.
package me.guivnf.mods.hats.client.render;

import me.guivnf.mods.hats.HatsMod;
import me.guivnf.mods.hats.common.hat.HatDefinition;
import me.guivnf.mods.hats.common.hat.HatPart;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import org.jetbrains.annotations.Nullable;
import java.awt.*;
import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public class HatTextureManager
{
    private static final Map<String, ResourceLocation> baseTextures = new HashMap<>();
    private static final LinkedHashMap<String, ResourceLocation> variants = new LinkedHashMap<>(64, 0.75f, true);
    private static final int MAX_VARIANTS = 256;
    private static long nextTextureId;

    @Nullable
    public static ResourceLocation getTexture(HatDefinition def, HatPart part)
    {
        if (def.textureBytes == null || def.textureBytes.length == 0) return null;

        float hShift = part.hsb[0];
        float sShift = part.hsb[1];
        float bShift = part.hsb[2];

        boolean hasHsbShift = hShift != 0f || sShift != 0f || bShift != 0f;

        String cacheKey = def.getFullName() + "/" + (hasHsbShift ? hShift + "H" + sShift + "S" + bShift + "B" : "base");
        var cache = hasHsbShift ? variants : baseTextures;
        return cache.computeIfAbsent(cacheKey, k -> uploadTexture(k, def.textureBytes, hShift, sShift, bShift));
    }

    @Nullable
    private static ResourceLocation uploadTexture(String key, byte[] pngBytes, float hShift, float sShift, float bShift)
    {
        try {
            com.mojang.blaze3d.platform.NativeImage image =
                com.mojang.blaze3d.platform.NativeImage.read(new ByteArrayInputStream(pngBytes));

            if (hShift != 0f || sShift != 0f || bShift != 0f) {
                for (int x = 0; x < image.getWidth(); x++) {
                    for (int y = 0; y < image.getHeight(); y++) {
                        int abgr = image.getPixelRGBA(x, y);
                        int alpha = (abgr >> 24) & 0xff;
                        if (alpha == 0) continue;

                        int blue  = (abgr >> 16) & 0xff;
                        int green = (abgr >> 8)  & 0xff;
                        int red   =  abgr         & 0xff;

                        float[] hsb = Color.RGBtoHSB(red, green, blue, null);
                        hsb[0] = (hsb[0] + hShift) % 1f;
                        if (hsb[0] < 0) hsb[0] += 1f;
                        hsb[1] = Math.max(0, Math.min(1, hsb[1] * (1 + sShift)));
                        hsb[2] = Math.max(0, Math.min(1, hsb[2] * (1 + bShift)));

                        int rgb = Color.HSBtoRGB(hsb[0], hsb[1], hsb[2]);
                        int r = (rgb >> 16) & 0xff;
                        int g = (rgb >> 8)  & 0xff;
                        int b =  rgb         & 0xff;
                        image.setPixelRGBA(x, y, (alpha << 24) | (b << 16) | (g << 8) | r);
                    }
                }
            }

            DynamicTexture dynamicTexture = new DynamicTexture(image);
            ResourceLocation location = ResourceLocation.fromNamespaceAndPath(HatsMod.MOD_ID, "dynamic/" + nextTextureId++);
            Minecraft.getInstance().getTextureManager().register(location, dynamicTexture);
            return location;
        } catch (Exception e) {
            HatsMod.LOGGER.error("Failed to upload texture for hat key '{}': {}", key, e.getMessage());
            return null;
        }
    }

    // Ticks run between frames, after submitted vertices have finished using the old textures.
    public static void trimVariants() {
        while (variants.size() > MAX_VARIANTS) {
            release(variants.pollFirstEntry().getValue());
        }
    }

    private static void release(ResourceLocation texture) {
        Minecraft.getInstance().getTextureManager().release(texture);
        HatRenderTypes.release(texture);
    }

    public static void evict(String hatName) {
        String prefix = hatName + "/";
        for (var cache : java.util.List.of(baseTextures, variants)) {
            cache.entrySet().removeIf(entry -> {
                if (!entry.getKey().startsWith(prefix)) return false;
                release(entry.getValue());
                return true;
            });
        }
    }

    public static void clearAll() {
        baseTextures.values().forEach(HatTextureManager::release);
        variants.values().forEach(HatTextureManager::release);
        baseTextures.clear();
        variants.clear();
    }
}
