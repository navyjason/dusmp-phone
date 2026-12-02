package net.dusmp.phone;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import java.time.Duration;
import java.util.UUID;
import java.util.List;
import java.util.Iterator;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.SkullBlockEntity;

@EventBusSubscriber(modid="dusmp_phone",value=Dist.CLIENT)
public final class PhoneHeads {
    private static final Cache<UUID, CompletableFuture<PlayerSkin>> remote = CacheBuilder.newBuilder()
            .maximumSize(96).expireAfterWrite(Duration.ofMinutes(10)).build();
    private static final AtomicInteger loading = new AtomicInteger();
    private static Iterator<PlayerInfo> roster=List.<PlayerInfo>of().iterator();
    private static int ticks;
    // ArThou makes its ready dynamic texture available here until its client state clears.
    private static final MethodHandle wardrobeSkin = findWardrobe();
    private static MethodHandle findWardrobe() {
        try {
            Class<?> textures = Class.forName("dev.arthou.skins.client.Textures", false, PhoneHeads.class.getClassLoader());
            return MethodHandles.publicLookup().findStatic(textures, "skin", MethodType.methodType(String.class, UUID.class));
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }

    private static ResourceLocation selectedSkin(UUID id) {
        if (wardrobeSkin == null) return null;
        try {
            String texture = (String) wardrobeSkin.invokeExact(id);
            return texture == null || texture.isBlank() ? null : ResourceLocation.tryParse(texture);
        } catch (VirtualMachineError | ThreadDeath fatal) {
            throw fatal;
        } catch (Throwable unavailable) {
            return null;
        }
    }

    static void draw(GuiGraphics g, String author, String sender, int x, int y, int size) {
        var connection = Handset.mc.getConnection();
        if (connection == null) return;
        UUID id = null;
        if (author.length() == 36) {
            try { id = UUID.fromString(author); }
            catch (IllegalArgumentException ignored) { }
        } else if (author.isEmpty() && !sender.isEmpty()) {
            var byName = connection.getPlayerInfo(sender);
            if (byName != null) id = byName.getProfile().getId();
        }
        if (id == null) {
            String glyph = author.startsWith("discord:") ? "D" : sender.isEmpty() ? "?" : sender.substring(0, sender.offsetByCodePoints(0, 1));
            int width = Handset.mc.font.width(glyph);
            g.drawString(Handset.mc.font, glyph, x + (size-width)/2, y + (size-8)/2, 0xffb6bcef, false);
            return;
        }
        var entry=RetainedHeads.entry(id);
        var wardrobe=selectedSkin(id);
        if(wardrobe!=null && !Boolean.FALSE.equals(entry.expectsCustom)){
            RetainedHeads.observe(entry,wardrobe,true,wardrobeSkin!=null);
            PlayerFaceRenderer.draw(g,wardrobe,x,y,size);return;
        }
        var online=connection.getPlayerInfo(id);
        var fallback=DefaultPlayerSkin.get(id);
        if(online!=null){
            var live=online.getSkin().texture();
            if(!live.equals(fallback.texture())){
                RetainedHeads.observe(entry,live,false,wardrobeSkin!=null);
                boolean awaiting=Boolean.TRUE.equals(entry.expectsCustom) || entry.expectsCustom==null
                        && wardrobeSkin!=null && entry.portrait!=null && entry.portrait.custom();
                if(awaiting && RetainedHeads.draw(entry,g,x,y,size))return;
                PlayerFaceRenderer.draw(g,live,x,y,size);return;
            }
        }
        if(RetainedHeads.draw(entry,g,x,y,size))return;
        var texture=online==null && entry.loaded?remoteSkin(id).texture():fallback.texture();
        if(!texture.equals(fallback.texture()))RetainedHeads.observe(entry,texture,false,wardrobeSkin!=null);
        PlayerFaceRenderer.draw(g,texture,x,y,size);
    }

    /** Called only for revision-accepted ArThou appearance data, before a fresh texture finishes loading. */
    public static void wardrobe(UUID id,long revision,boolean custom){
        Handset.mc.execute(()->RetainedHeads.wardrobe(RetainedHeads.entry(id),revision,custom));
    }
    @SubscribeEvent public static void observePlayers(ClientTickEvent.Post tick){
        if(++ticks%5!=0 || Handset.mc.player==null || Handset.mc.getConnection()==null)return;
        var connection=Handset.mc.getConnection();
        if(!roster.hasNext())roster=List.copyOf(connection.getOnlinePlayers()).iterator();
        for(int i=0;i<2 && roster.hasNext();i++){
            var player=roster.next();var id=player.getProfile().getId();
            if(connection.getPlayerInfo(id)!=player)continue;
            var entry=RetainedHeads.entry(id);var custom=selectedSkin(id);
            if(custom!=null)RetainedHeads.observe(entry,custom,true,wardrobeSkin!=null);
            else{
                var live=player.getSkin().texture();
                if(!live.equals(DefaultPlayerSkin.get(id).texture()))RetainedHeads.observe(entry,live,false,wardrobeSkin!=null);
            }
        }
    }
    @SubscribeEvent public static void disconnect(ClientPlayerNetworkEvent.LoggingOut event){
        roster=List.<PlayerInfo>of().iterator();RetainedHeads.disconnect();remote.invalidateAll();
    }

    private static PlayerSkin remoteSkin(UUID id) {
        var fallback = DefaultPlayerSkin.get(id);
        var known = remote.getIfPresent(id);
        if (known != null) return known.getNow(fallback);
        // Rendering happens on one client thread. Skulls already resolve signed profiles off-thread in vanilla.
        if (loading.get() >= 3) return fallback;
        loading.incrementAndGet();
        try {
            var skins = Handset.mc.getSkinManager();
            var future = SkullBlockEntity.fetchGameProfile(id).thenCompose(profile ->
                    profile.map(skins::getOrLoad).orElseGet(() -> CompletableFuture.completedFuture(fallback)))
                    .exceptionally(error -> fallback);
            remote.put(id, future);
            future.whenComplete((skin, error) -> loading.decrementAndGet());
            return future.getNow(fallback);
        } catch (RuntimeException unavailable) {
            loading.decrementAndGet();
            remote.put(id, CompletableFuture.completedFuture(fallback));
            return fallback;
        }
    }
}
