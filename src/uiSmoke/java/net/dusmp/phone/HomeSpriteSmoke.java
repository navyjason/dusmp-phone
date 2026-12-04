package net.dusmp.phone;

import com.mojang.blaze3d.pipeline.TextureTarget;
import java.nio.file.Files;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractButton;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

@EventBusSubscriber(modid="dusmp_phone",value=Dist.CLIENT)
public final class HomeSpriteSmoke {
    private static int frames, startFrame, phase, initialHash, screenHash, firstCell, renders, warmedRenders;
    private static long deadline;
    private static PlayerPose previous;
    private static boolean changed;
    @SubscribeEvent public static void frame(ScreenEvent.Render.Post event) {
        if(event.getScreen() instanceof PhoneScreen)frames++;
    }

    @SubscribeEvent public static void model(RenderLivingEvent.Pre<?,?> event) throws ReflectiveOperationException {
        if(System.getenv("DUOS_HOME_SPRITE")==null || event.getEntity()!=Minecraft.getInstance().player)return;
        var f=PlayerPreview.class.getDeclaredField("rendering");
        f.setAccessible(true);
        if(f.get(null)!=null)renders++;
    }
    private static Object field(Object o,String name) throws ReflectiveOperationException {
        var f=o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }
    private static int atlas(TextureTarget target) {
        int transparent=0,painted=0;
        var hash=new int[PlayerPose.FRAMES];
        try(var image=new com.mojang.blaze3d.platform.NativeImage(target.width,target.height,false)){
            com.mojang.blaze3d.platform.GlStateManager._bindTexture(target.getColorTextureId());
            image.downloadTexture(0,false);
            int width=target.width/PlayerPose.FRAMES;
            for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++){
                int color=image.getPixelRGBA(x,y);
                if((color>>>24)==0)transparent++;else painted++;
                hash[x/width]=31*hash[x/width]+color;
            }
        }
        Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
        if(transparent<80 || painted<200 || Arrays.stream(hash).distinct().count()<3)
            throw new IllegalStateException("Animation cells are empty or identical: "+Arrays.toString(hash));
        return Arrays.hashCode(hash);
    }

    private static void press(Minecraft mc,String label) {
        var b=mc.screen.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(button->button.getMessage().getString().equals(label)).findFirst().orElseThrow();
        b.onPress();
    }

    static boolean check(Minecraft mc) throws Exception {
        if(deadline==0){
            deadline=System.nanoTime()+45_000_000_000L;
            mc.options.screenEffectScale().set(0d);
            return false;
        }
        if(System.nanoTime()>deadline)throw new IllegalStateException("Timed out at sprite phase "+phase);
        if(!(mc.screen instanceof PhoneScreen) || frames<8)return false;
        var child=mc.screen.children().stream().filter(PlayerPreview.class::isInstance).findFirst();
        if(child.isEmpty())return false;
        var preview=(PlayerPreview)child.get();
        var sprite=(HomePlayerSprite)field(preview,"sprite");
        var target=(TextureTarget)field(sprite,"target");
        if(target==null || (int)field(sprite,"validFrames")!=15)return false;
        int cell=(int)field(sprite,"currentFrame");
        if(phase==0){
            previous=preview.animation;
            initialHash=atlas(target);
            startFrame=frames;warmedRenders=renders;firstCell=cell;
            screenHash=Arrays.hashCode(PhoneUiSmoke.portraitPixels(mc,preview));
            phase++;
        }else if(phase==1){
            if(!changed && cell!=firstCell)changed=screenHash!=Arrays.hashCode(PhoneUiSmoke.portraitPixels(mc,preview));
            if(!changed || frames-startFrame<60)return false;
            if(renders!=warmedRenders || renders<4)throw new IllegalStateException("Warm model render counts: "+warmedRenders+" to "+renders);
            double x=preview.getX()+preview.getWidth()*.5,y=preview.getY()+preview.getHeight()*.5;
            mc.screen.mouseClicked(x,y,0);
            mc.screen.mouseDragged(x+20,y,0,20,0);
            mc.screen.mouseReleased(x+20,y,0);
            phase++;
        }else if(phase==2 && renders>warmedRenders){
            if(initialHash==atlas(target))throw new IllegalStateException("Drag did not change sprite pixels");
            press(mc,"Home");
            mc.resizeDisplay();
            var current=mc.screen.children().stream().filter(PlayerPreview.class::isInstance)
                    .map(PlayerPreview.class::cast).findFirst().orElseThrow();
            if(current.animation!=previous)throw new IllegalStateException("Redraw or resize rerolled the animation");
            press(mc,"Settings");
            if(mc.screen.children().stream().anyMatch(w->w instanceof AbstractButton b && b.getMessage().getString().equals("Sprite animation")))
                throw new IllegalStateException("Settings contains an animation picker");
            press(mc,"Home");
            if(field(sprite,"target")!=null)throw new IllegalStateException("Leaving Home retained its atlas");
            phase++;
        }else if(phase==3){
            if(preview.animation==previous)throw new IllegalStateException("Settings return repeated the previous animation");
            previous=preview.animation;
            press(mc,"ID");
            press(mc,"Back");
            phase++;
        }else if(phase==4){
            if(preview.animation==previous)throw new IllegalStateException("External app return repeated the previous animation");
            previous=preview.animation;
            mc.setScreen(null);
            if(field(sprite,"target")!=null)throw new IllegalStateException("Closing Home retained the atlas");
            net.minecraft.client.KeyMapping.click(mc.options.keyUse.getKey());
            phase++;
        }else if(phase==5){
            if(preview.animation==previous)throw new IllegalStateException("Reopening the phone repeated the previous animation");
            Screenshot.grab(mc.gameDirectory,"home-sprite-"+java.time.LocalDate.now()+".png",mc.getMainRenderTarget(),ignored->{});
            mc.setScreen(null);
            Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),
                    "PASS: animated framebuffer pixels; four cached skin frames; zero extra player model renders over 60 warm frames; drag rotates; resize and redraw keep the loop; returning from Settings, ID and reopening the phone choose different animations; no animation picker.");
            return true;
        }
        return false;
    }
}
