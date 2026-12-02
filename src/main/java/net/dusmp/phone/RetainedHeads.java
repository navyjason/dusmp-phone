package net.dusmp.phone;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import net.dusmp.phone.mixin.HeadSkinFile;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.resources.ResourceLocation;

/** Render-thread entries; the single bounded worker serializes all local portrait file access. */
final class RetainedHeads {
    private static final Map<UUID,Entry> recent=new LinkedHashMap<>(128,.75f,true);
    private static final ThreadPoolExecutor files=new ThreadPoolExecutor(0,1,20,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(96),r->{Thread t=new Thread(r,"DuOS cached faces");t.setDaemon(true);return t;});
    private static final int CAPACITY=192;
    static final class Entry {
        final UUID id;
        final Path path;
        boolean loaded,reading,extracting,dirty;
        long retryAt,revision=Long.MIN_VALUE,epoch;
        Boolean expectsCustom;
        HeadPortrait portrait;
        ResourceLocation uploaded,source;
        WeakReference<AbstractTexture> captured=new WeakReference<>(null);
        Entry(UUID id){
            this.id=id;this.path=Handset.mc.gameDirectory.toPath().resolve("duos-cache/heads").resolve(id+".face");
        }
        void dropTexture(){
            if(uploaded!=null)Handset.mc.getTextureManager().release(uploaded);
            uploaded=null;
        }
    }
    static Entry entry(UUID id){
        Entry e=recent.get(id);
        if(e==null){
            e=new Entry(id);recent.put(id,e);
            if(recent.size()>CAPACITY){
                var it=recent.values().iterator();Entry old=it.next();it.remove();old.dropTexture();
            }
        }
        if(!e.loaded && !e.reading)read(e);
        if(e.dirty && System.nanoTime()>=e.retryAt)persist(e);
        return e;
    }
    private static boolean work(Runnable task){
        try{files.execute(task);return true;}
        catch(RejectedExecutionException full){return false;}
    }
    private static void read(Entry e){
        if(System.nanoTime()<e.retryAt)return;
        e.reading=work(()->{
            HeadPortrait loaded=null;
            try{loaded=HeadPortrait.load(e.path);}catch(IOException invalid){/* A later live skin repairs the entry. */}
            HeadPortrait found=loaded;
            Handset.mc.execute(()->{
                e.reading=false;e.loaded=true;
                if(recent.get(e.id)!=e)return;
                if(found!=null && found.custom() && Boolean.FALSE.equals(e.expectsCustom)){
                    e.dirty=true;persist(e);
                }else e.portrait=found;
            });
        });
        if(!e.reading)e.retryAt=System.nanoTime()+1_000_000_000L;
    }
    static void wardrobe(Entry e,long revision,boolean wantsCustom){
        if(revision<e.revision)return;
        e.revision=revision;e.expectsCustom=wantsCustom;
        e.epoch++;e.source=null;
        if(!wantsCustom && e.portrait!=null && e.portrait.custom()){
            e.portrait=null;e.dropTexture();e.dirty=true;persist(e);
        }
    }
    static void disconnect(){
        for(Entry e:recent.values()){
            e.expectsCustom=null;e.revision=Long.MIN_VALUE;e.epoch++;e.source=null;e.captured.clear();
        }
    }
    static void observe(Entry e,ResourceLocation source,boolean custom,boolean wardrobeInstalled){
        if(!e.loaded || e.extracting || System.nanoTime()<e.retryAt || source==null)return;
        if(custom && Boolean.FALSE.equals(e.expectsCustom))return;
        if(!custom && (Boolean.TRUE.equals(e.expectsCustom) || wardrobeInstalled && e.expectsCustom==null
                && e.portrait!=null && e.portrait.custom()))return;
        var texture=Handset.mc.getTextureManager().getTexture(source,null);
        if(texture==null || source.equals(e.source) && texture==e.captured.get())return;
        if(texture instanceof DynamicTexture dyn && dyn.getPixels()!=null){
            var image=dyn.getPixels();
            HeadPortrait fresh=HeadPortrait.sample(custom,source.toString(),image.getWidth(),image.getHeight(),image::getPixelRGBA);
            if(fresh!=null)accept(e,source,texture,fresh);
        }else if(!custom && texture instanceof HeadSkinFile file){
            var cached=file.dusmpPhone$skinFile();long epoch=e.epoch;
            e.extracting=work(()->{
                HeadPortrait result=null;
                try{result=HeadPortrait.vanilla(source.toString(),cached);}catch(IOException | RuntimeException invalid){/* Retry on a subsequent observation. */}
                HeadPortrait fresh=result;
                Handset.mc.execute(()->{
                    e.extracting=false;
                    if(recent.get(e.id)!=e || e.epoch!=epoch)return;
                    if(fresh==null)e.retryAt=System.nanoTime()+3_000_000_000L;
                    else accept(e,source,texture,fresh);
                });
            });
            if(!e.extracting)e.retryAt=System.nanoTime()+1_000_000_000L;
        }
    }
    private static void accept(Entry e,ResourceLocation source,AbstractTexture texture,HeadPortrait fresh){
        e.captured=new WeakReference<>(texture);e.source=source;
        if(fresh.same(e.portrait))return;
        e.portrait=fresh;e.dropTexture();e.dirty=true;persist(e);
    }
    private static void persist(Entry e){
        HeadPortrait data=e.portrait;
        e.dirty=false;
        if(!work(()->{
            try{if(data==null)Files.deleteIfExists(e.path);else data.save(e.path);}
            catch(IOException | RuntimeException failure){
                Handset.mc.execute(()->{
                    if(recent.get(e.id)==e && e.portrait==data){
                        e.dirty=true;e.retryAt=System.nanoTime()+5_000_000_000L;
                    }
                });
            }
        })){e.dirty=true;e.retryAt=System.nanoTime()+1_000_000_000L;}
    }
    static boolean draw(Entry e,GuiGraphics g,int x,int y,int size){
        var face=e.portrait;if(face==null)return false;
        int n=face.side();
        if(e.uploaded==null){
            var image=new NativeImage(n,n,false);
            for(int j=0;j<n;j++)for(int i=0;i<n;i++)image.setPixelRGBA(i,j,face.pixels()[j*n+i]);
            e.uploaded=ResourceLocation.fromNamespaceAndPath(PhoneMod.ID,"cached_head/"+e.id);
            Handset.mc.getTextureManager().register(e.uploaded,new DynamicTexture(image));
        }
        RenderSystem.enableBlend();
        g.blit(e.uploaded,x,y,size,size,0f,0f,n,n,n,n);
        RenderSystem.disableBlend();return true;
    }
}
