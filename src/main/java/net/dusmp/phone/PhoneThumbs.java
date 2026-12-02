package net.dusmp.phone;

import com.google.gson.JsonObject;
import java.util.*;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

/** Each screen owns its visible media textures; never reuse an attachment across conversation audiences. */
final class PhoneThumbs {
    record Thumb(ResourceLocation texture,int width,int height,String kind) {
        void cover(GuiGraphics g,int left,int top,int w,int h){
            double scale=Math.max(w/(double)width,h/(double)height);
            int sw=Math.min(width,Math.max(1,(int)Math.round(w/scale))),sh=Math.min(height,Math.max(1,(int)Math.round(h/scale)));
            g.blit(texture,left,top,w,h,(width-sw)/2f,(height-sh)/2f,sw,sh,width,height);
        }
        void draw(GuiGraphics g,int left,int top,int width,int height) {
            double ratio=Math.min(width/(double)this.width,height/(double)this.height);
            int w=Math.max(1,(int)(this.width*ratio)),h=Math.max(1,(int)(this.height*ratio));
            g.blit(texture,left+(width-w)/2,top+(height-h)/2,w,h,0,0,this.width,this.height,this.width,this.height);
        }
    }
    private final Map<String,Thumb> loaded=new LinkedHashMap<>();
    private final Set<String> failed=new HashSet<>();
    private String pending="";
    private int generation;
    private int retrySeconds;
    private long retryAt;
    Thumb get(String id){return loaded.get(id);}
    boolean unavailable(String id){return failed.contains(id);}
    void loadVisible(String id) {
        if(id.isEmpty() || !pending.isEmpty() || loaded.containsKey(id) || failed.contains(id)
                || retrySeconds>0 && System.nanoTime()-retryAt<0 || !Handset.idle())return;
        pending=id;
        int view=generation;
        var q=new JsonObject();q.addProperty("asset",id);q.addProperty("thumb",true);
        Handset.request("open",q,r->{
            if(view!=generation)return;
            if(!r.has("data")){
                pending="";
                if(r.has("error") && "Attachment unavailable".equals(r.get("error").getAsString()))failed.add(id);
                else {
                    // A saturated or disconnected service affects every visible tile on this screen.
                    retrySeconds=retrySeconds==0?1:Math.min(16,2*retrySeconds);
                    retryAt=System.nanoTime()+TimeUnit.SECONDS.toNanos(retrySeconds);
                }
                return;
            }
            retrySeconds=0;
            PhotoTextures.decode(r.get("data").getAsString(),()->generation==view,image->{
                pending="";
                var texture=Handset.mc.getTextureManager().register("dusmp_thumb",new DynamicTexture(image));
                if(loaded.size()==24) {
                    var oldest=loaded.keySet().iterator().next();
                    Handset.mc.getTextureManager().release(loaded.remove(oldest).texture());
                }
                loaded.put(id,new Thumb(texture,image.getWidth(),image.getHeight(),PhoneScreen.str(r,"type")));
            },()->{pending="";failed.add(id);});
        });
    }
    void clear(){clearExcept("");}
    void clearExcept(String retained) {
        generation++;pending="";retrySeconds=0;failed.clear();
        loaded.entrySet().removeIf(entry->{
            if(entry.getKey().equals(retained))return false;
            Handset.mc.getTextureManager().release(entry.getValue().texture());
            return true;
        });
    }
}
