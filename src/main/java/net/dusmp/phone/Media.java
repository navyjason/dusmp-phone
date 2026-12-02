package net.dusmp.phone;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import me.chrr.camerapture.util.ImageUtil;
import java.io.*;
import java.nio.file.*;
import java.util.Base64;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Screenshot;

final class Media {
    interface Target {
        void setStatus(String message);
        void upload(byte[] bytes,String type,String name);
    }
    private static boolean encoding;
    static void capture(PhoneScreen parent){CameraScreen.openPhone(parent);}
    /** Read this frame's source pixels before the flash, viewfinder and other controls are drawn. */
    static void shutter(CameraScreen screen,CameraChrome.Box exposure){
        if(encoding){screen.setStatus("Finishing your photo");return;}
        var mc=Handset.mc;
        NativeImage pixels;
        try{pixels=Screenshot.takeScreenshot(mc.getMainRenderTarget());}
        catch(RuntimeException failure){screen.setStatus("Camera capture failed");return;}
        encoding=true;var connection=mc.getConnection();
        CompletableFuture.supplyAsync(()->{
            try(pixels){
                if(exposure.w()==pixels.getWidth() && exposure.h()==pixels.getHeight())return encodePhoto(pixels);
                try(var crop=new NativeImage(exposure.w(),exposure.h(),false)){
                    pixels.copyRect(crop,exposure.x(),exposure.y(),0,0,crop.getWidth(),crop.getHeight(),false,false);
                    return encodePhoto(crop);
                }
            }catch(IOException ex){throw new UncheckedIOException(ex);}
        }).whenComplete((bytes,error)->mc.execute(()->{
            encoding=false;
            if(mc.getConnection()!=connection || mc.player==null)return;
            if(error==null)screen.finishCapture(bytes);else screen.setStatus("Camera capture failed");
        }));
    }
    private static byte[] encodePhoto(NativeImage image) throws IOException {
        return ImageUtil.compressIntoWebP(ImageUtil.clampSize(ImageUtil.fromNativeImage(image),1440),0.88f);
    }
    static void pick(Target screen) {
        if(screen instanceof net.minecraft.client.gui.screens.Screen parent)
            Handset.mc.setScreen(new StillImagePicker(parent,screen));
    }
    static void importFile(Target screen,Path path) {
        CompletableFuture.supplyAsync(()->{
            try{return StillImages.read(path);}
            catch(IOException ex){throw new UncheckedIOException(ex);}
        }).whenComplete((bytes,err)->Handset.mc.execute(()->{
            if(Handset.mc.screen!=screen)return;
            if(err==null){screen.upload(bytes,"photo",path.getFileName().toString());return;}
            Throwable cause=err.getCause();
            String reason=cause instanceof UncheckedIOException io?io.getCause().getMessage():"Cannot read this image";
            screen.setStatus(reason==null?"Cannot read this image":reason);
        }));
    }
    static void play(PhoneScreen screen,String id) {
        var q=new JsonObject();q.addProperty("asset",id);
        screen.voiceRequest("open",q,r->audio(Base64.getDecoder().decode(r.get("data").getAsString())));
    }
    static void audio(byte[] data) {
        VoiceNotePlayback.play(data, Voice.client(), Handset.mc, Handset::notify);
    }
}
