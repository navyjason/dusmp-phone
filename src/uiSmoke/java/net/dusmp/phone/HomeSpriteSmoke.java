package net.dusmp.phone;

import com.mojang.blaze3d.pipeline.TextureTarget;
import java.nio.file.Files;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

@EventBusSubscriber(modid="dusmp_phone",value=Dist.CLIENT)
public final class HomeSpriteSmoke {
    private static int frames, startFrame, phase, initialHash;
    private static long captureTime;
    private static HomePlayerSprite sprite;
    @SubscribeEvent public static void frame(ScreenEvent.Render.Post event) {
        if(event.getScreen() instanceof PhoneScreen)frames++;
    }

    private static Object field(Object o,String name) throws ReflectiveOperationException {
        var f=o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }
    private static int[] sample(TextureTarget target) {
        int transparent=0,painted=0,hash=1;
        try(var image=new com.mojang.blaze3d.platform.NativeImage(target.width,target.height,false)){
            com.mojang.blaze3d.platform.GlStateManager._bindTexture(target.getColorTextureId());
            image.downloadTexture(0,false);
            for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++){
                int color=image.getPixelRGBA(x,y);
                if((color>>>24)==0)transparent++;else painted++;
                hash=31*hash+color;
            }
        }
        // Screenshot may leave its source bound for reading.
        Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
        if(transparent<20 || painted<50)throw new IllegalStateException("Empty or opaque Home portrait "+transparent+"/"+painted);
        return new int[]{hash,painted};
    }
    static boolean check(Minecraft mc) throws Exception {
        if(!(mc.screen instanceof PhoneScreen) || frames<8)return false;
        var preview=(PlayerPreview)mc.screen.children().stream().filter(PlayerPreview.class::isInstance).findFirst().orElseThrow();
        sprite=(HomePlayerSprite)field(preview,"sprite");
        var target=(TextureTarget)field(sprite,"target");
        if(target==null)return false;
        long last=(long)field(sprite,"nextTurn");
        if(phase==0){
            initialHash=sample(target)[0];
            startFrame=frames;captureTime=last;phase++;
        }else if(phase==1 && frames-startFrame>=60){
            if(last!=captureTime)throw new IllegalStateException("Idle portrait rebuilt during "+(frames-startFrame)+" frames");
            double x=preview.getX()+preview.getWidth()*.5,y=preview.getY()+preview.getHeight()*.5;
            mc.screen.mouseClicked(x,y,0);
            mc.screen.mouseDragged(x+20,y,0,20,0);
            mc.screen.mouseReleased(x+20,y,0);
            phase++;
        }else if(phase==2 && last!=captureTime){
            var turned=sample(target);
            if(initialHash==turned[0])throw new IllegalStateException("Drag did not change sprite pixels");
            Screenshot.grab(mc.gameDirectory,"home-sprite.png",mc.getMainRenderTarget(),ignored->{});
            mc.setScreen(null);
            if(field(sprite,"target")!=null)throw new IllegalStateException("Closing Home retained the portrait buffer");
            Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"PASS: 60 idle frames without a portrait rebuild; drag changed sprite; "+turned[1]+" painted pixels; target released on close.");
            return true;
        }
        return false;
    }
}
