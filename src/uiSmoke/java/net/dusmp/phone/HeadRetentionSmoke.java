package net.dusmp.phone;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;

/** Local, isolated ArThou/vanilla check. It uses only an invented UUID asset and generated colors. */
final class HeadRetentionSmoke {
    private static int phase;
    private static Path file;
    private static UUID id;
    private static JsonObject look;
    private static Class<?> textures;
    private static HeadPortrait live;
    private static long deadline;
    private static final int BASE=0xff12a95c,HAT=0xffdf741a;
    private static void check(boolean value,String reason){if(!value)throw new AssertionError(reason);}
    static void tick(Minecraft mc)throws Exception{
        if(mc.player==null || mc.screen!=null)return;
        if(phase==0){
            deadline=System.nanoTime()+15_000_000_000L;
            id=mc.player.getUUID();file=RetainedHeads.entry(id).path;
            textures=Class.forName("dev.arthou.skins.client.Textures");
            BufferedImage skin=new BufferedImage(64,64,BufferedImage.TYPE_INT_ARGB);
            for(int y=8;y<16;y++)for(int x=8;x<16;x++)skin.setRGB(x,y,BASE);
            skin.setRGB(40,8,HAT);
            ByteArrayOutputStream png=new ByteArrayOutputStream();ImageIO.write(skin,"png",png);
            Path vanilla=mc.gameDirectory.toPath().resolve("retention-vanilla.png");Files.write(vanilla,png.toByteArray());
            live=HeadPortrait.vanilla("minecraft:skins/test",vanilla.toFile());
            check(live!=null && live.side()==8 && live.pixels()[0]!=live.pixels()[1],"Vanilla face and hat overlay");
            JsonObject asset=new JsonObject();asset.addProperty("id",UUID.randomUUID().toString());
            asset.addProperty("image_data",Base64.getEncoder().encodeToString(png.toByteArray()));asset.addProperty("model","classic");
            look=new JsonObject();look.addProperty("minecraft_uuid",id.toString());look.addProperty("revision",9);look.add("skin",asset);
            textures.getMethod("appearance",JsonObject.class).invoke(null,look);phase++;return;
        }
        check(System.nanoTime()<deadline,"Face cache phase "+phase+" timed out");
        if(phase==1){
            var e=RetainedHeads.entry(id);
            if(!Boolean.TRUE.equals(e.expectsCustom) || e.portrait==null || !e.portrait.custom() || !Files.isRegularFile(file))return;
            HeadPortrait cached=HeadPortrait.load(file);
            if(cached==null || !cached.same(e.portrait))return;
            check(Arrays.equals(cached.pixels(),live.pixels()),"Native ArThou texture differs from vanilla reference");
            var stale=look.deepCopy();stale.addProperty("revision",8);stale.add("skin",JsonNull.INSTANCE);
            textures.getMethod("appearance",JsonObject.class).invoke(null,stale);
            check(Boolean.TRUE.equals(e.expectsCustom),"Out-of-order clear removed a newer skin");
            textures.getMethod("clear").invoke(null);RetainedHeads.disconnect();
            mc.getConnection().handlePlayerInfoRemove(new ClientboundPlayerInfoRemovePacket(List.of(id)));
            var field=RetainedHeads.class.getDeclaredField("recent");field.setAccessible(true);
            ((Map<?,?>)field.get(null)).remove(id);
            check(mc.getConnection().getPlayerInfo(id)==null,"Fixture still online");
            phase++;return;
        }
        if(phase==2){
            var g=new GuiGraphics(mc,mc.renderBuffers().bufferSource());
            PhoneHeads.draw(g,id.toString(),"Test player",0,0,8);g.flush();
            var e=RetainedHeads.entry(id);
            if(!e.loaded || e.uploaded==null)return;
            var texture=mc.getTextureManager().getTexture(e.uploaded,null);
            check(texture instanceof net.minecraft.client.renderer.texture.DynamicTexture,"Offline face was not registered");
            var img=((net.minecraft.client.renderer.texture.DynamicTexture)texture).getPixels();
            check(img.getPixelRGBA(0,0)==live.pixels()[0] && img.getPixelRGBA(1,0)==live.pixels()[1],"Reloaded pixels changed");
            var off=look.deepCopy();off.addProperty("revision",10);off.add("skin",JsonNull.INSTANCE);
            textures.getMethod("appearance",JsonObject.class).invoke(null,off);phase++;return;
        }
        if(phase==3 && !Files.exists(file)){
            check(RetainedHeads.entry(id).portrait==null,"Explicit wardrobe clear did not retire the custom portrait");
            Files.writeString(mc.gameDirectory.toPath().resolve("head-retention.txt"),
                    "PASS closed-phone scanner captured a real ArThou 0.1.3 dynamic texture; base and hat match vanilla PNG; old revision ignored; cleared ArThou and memory; removed PlayerInfo; disk-restored offline face drawn with matching pixels; explicit newer skin reset retired custom portrait.");
            phase++;mc.stop();
        }
    }
}
