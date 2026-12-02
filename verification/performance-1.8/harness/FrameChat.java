package net.dusmp.probe;

import com.google.gson.JsonObject;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

/** Retail-only test driver. Input goes through the shipped Screen; observations never construct product rows or textures. */
public final class FrameChat {
    private static final String GROUP="Harbor photo walk";
    private static final Map<Class<?>, Map<String,Field>> fields=new HashMap<>();
    private static final Set<String> seenRows=new HashSet<>(), seenTextures=new HashSet<>(), types=new HashSet<>();
    private static int startRows, wheelEvents, samples, mediaRows, readyMediaRows, quotedRows, reactionRows;
    private static int firstSeek, maxPageRows;
    private static long firstSeekTime;

    public static String[] modes(){return new String[]{"global_rich","gallery_scroll","quack_scroll","social_scroll"};}

    private static Object field(Object owner,String name){
        var local=fields.computeIfAbsent(owner.getClass(),ignored->new HashMap<>());
        var f=local.get(name);
        try{
            if(f==null){
                for(Class<?> type=owner.getClass();type!=null;type=type.getSuperclass()){
                    try{f=type.getDeclaredField(name);break;}catch(NoSuchFieldException missing){}
                }
                if(f==null)throw new NoSuchFieldException(name);
                f.setAccessible(true);local.put(name,f);
            }
            return f.get(owner);
        }catch(ReflectiveOperationException e){throw new IllegalStateException("Retail probe field "+name,e);}
    }

    private static void press(Minecraft m,AbstractWidget w){
        double x=w.getX()+w.getWidth()*.5,y=w.getY()+w.getHeight()*.5;
        if(!m.screen.mouseClicked(x,y,0))throw new IllegalStateException("Control missed "+w.getMessage().getString());
        m.screen.mouseReleased(x,y,0);
    }
    private static void launch(Minecraft m,String item) throws ReflectiveOperationException{
        var cls=Class.forName("net.dusmp.phone.Handset");
        var open=cls.getDeclaredMethod("open",String.class);open.setAccessible(true);open.invoke(null,"Home");
        for(var child:m.screen.children())if(child instanceof AbstractWidget w && w.getMessage().getString().equals(item)){
            press(m,w);return;
        }
        throw new IllegalStateException("Missing launcher app "+item);
    }
    public static void open(Minecraft m,String mode){
        seenRows.clear();seenTextures.clear();types.clear();
        startRows=wheelEvents=samples=mediaRows=readyMediaRows=quotedRows=reactionRows=firstSeek=maxPageRows=0;firstSeekTime=0;
        try{
            switch(mode){
                case "global_rich" -> {
                    var cls=Class.forName("net.dusmp.phone.PhoneScreen");
                    var method=cls.getDeclaredMethod("chat",String.class);method.setAccessible(true);method.invoke(null,"global");
                }
                case "gallery_scroll" -> launch(m,"Gallery");
                case "quack_scroll" -> launch(m,"Quack");
                case "social_scroll" -> launch(m,"DuSocial");
                default -> throw new IllegalArgumentException(mode);
            }
        }catch(ReflectiveOperationException e){throw new IllegalStateException("Opening retail "+mode,e);}
    }

    private static String value(JsonObject row,String key){
        return !row.has(key)||row.get(key).isJsonNull()?"":row.get(key).getAsString();
    }
    @SuppressWarnings("unchecked")
    private static List<JsonObject> page(Screen screen){return (List<JsonObject>)field(screen,"entries");}
    private static String pageName(Screen screen){return (String)field(screen,"page");}
    private record Row(String id,String asset,String kind,boolean quoted,boolean reacted){}
    private static List<Row> visible(Screen screen,String mode){
        var result=new ArrayList<Row>();
        for(var child:screen.children()){
            if(!(child instanceof AbstractWidget w)||!w.visible)continue;
            String type=w.getClass().getSimpleName(),label=w.getMessage().getString();
            if((mode.equals("gallery_scroll")||mode.equals("quack_scroll")) && type.equals("DuOsEntry")){
                String id=(String)field(w,"asset");result.add(new Row(id,id,"photo",false,false));continue;
            }
            JsonObject msg=null;
            if(mode.equals("social_scroll") && type.equals("SocialBubble"))msg=(JsonObject)field(w,"row");
            if(mode.equals("global_rich") && type.equals("PhoneRow"))
                for(var entry:page(screen))if(label.contains(value(entry,"text")) && value(entry,"text").startsWith("Harbor log ")){msg=entry;break;}
            if(msg!=null)result.add(new Row(value(msg,"id"),value(msg,"asset"),value(msg,"type"),
                !value(msg,"quoted").isEmpty(),msg.has("reactions") && !msg.getAsJsonArray("reactions").isEmpty()));
        }
        return result;
    }

    private static boolean decoded(Minecraft m,Map<?,?> textures,String id){
        var thumb=textures.get(id);
        if(thumb==null || (int)field(thumb,"width")<=0 || (int)field(thumb,"height")<=0)return false;
        return m.getTextureManager().getTexture((ResourceLocation)field(thumb,"texture")) instanceof DynamicTexture;
    }
    private static Map<?,?> textures(Screen screen){return (Map<?,?>)field(field(screen,"thumbs"),"loaded");}

    public static boolean ready(Minecraft m,String mode){
        var screen=m.screen;
        if(screen==null || !screen.getClass().getName().equals("net.dusmp.phone.PhoneScreen"))return false;
        if((boolean)field(screen,"readError"))throw new IllegalStateException(mode+" service reported "+field(screen,"status"));
        if(mode.equals("social_scroll") && pageName(screen).equals("Messages")){
            for(var c:screen.children())if(c instanceof AbstractWidget w && w.getMessage().getString().startsWith(GROUP)){press(m,w);break;}
            return false;
        }
        var entries=page(screen);if(entries.size()<(mode.equals("quack_scroll")?20:25))return false;
        boolean content=switch(mode){
            case "global_rich" -> pageName(screen).equals("Conversation") && field(screen,"thread").equals("global")
                    && entries.stream().anyMatch(r->value(r,"text").startsWith("Harbor log "));
            case "gallery_scroll" -> pageName(screen).equals("Gallery") && entries.stream().anyMatch(r->value(r,"type").equals("photo")
                    && (value(r,"title").startsWith("Harbor frame ")||value(r,"title").equals("Camera photo")));
            case "quack_scroll" -> pageName(screen).equals("Quack") && entries.stream().anyMatch(r->value(r,"caption").contains("#harbor"));
            case "social_scroll" -> pageName(screen).equals("Conversation") && field(screen,"title").equals(GROUP)
                    && entries.stream().anyMatch(r->value(r,"text").startsWith("Walk note "));
            default -> false;
        };
        if(!content)return false;
        var rows=visible(screen,mode);var loaded=textures(screen);
        long images=rows.stream().filter(r->!r.asset.isEmpty()).count();
        if(images==0 && mode.equals("global_rich") && firstSeek<8 && System.nanoTime()-firstSeekTime>500_000_000L){
            firstSeek++;firstSeekTime=System.nanoTime();wheel(m,mode,1);return false;
        }
        if(images==0 || rows.stream().filter(r->!r.asset.isEmpty()).anyMatch(r->!decoded(m,loaded,r.asset)))return false;
        if((mode.equals("global_rich")||mode.equals("social_scroll")) && rows.stream().noneMatch(r->r.quoted&&r.reacted))return false;
        startRows=rows.size();return true;
    }

    private static void wheel(Minecraft m,String mode,int direction){
        var s=m.screen;Object viewport=field(s,"viewport");double x,y;
        if(viewport==null){
            x=(int)field(s,"x")+(int)field(s,"w")/2.0;
            y=(int)field(s,"y")+((int)field(s,"top")+(int)field(s,"h")-39)/2.0;
        }else{
            x=(int)field(viewport,"x")+(int)field(viewport,"width")/2.0;
            y=(int)field(viewport,"y")+(int)field(viewport,"height")/2.0;
        }
        double delta=mode.equals("global_rich")?direction:mode.equals("social_scroll")?direction*2.5:-direction*2.5;
        if(!s.mouseScrolled(x,y,0,delta))throw new IllegalStateException(mode+" wheel missed viewport");
    }
    public static void tick(Minecraft m,String mode,int ticks){
        if(ticks>0 && ticks%(mode.equals("global_rich")?12:5)==0){
            wheel(m,mode,(ticks/68)%2==0?1:-1);wheelEvents++;
        }
        if(ticks%5!=0)return;
        var s=m.screen;
        if((boolean)field(s,"readError"))throw new IllegalStateException(mode+" service reported "+field(s,"status"));
        var thumbs=field(s,"thumbs");if(!((Set<?>)field(thumbs,"failed")).isEmpty())throw new IllegalStateException("Unavailable seed media "+mode);
        samples++;maxPageRows=Math.max(maxPageRows,page(s).size());
        var loaded=textures(s);
        for(var row:visible(s,mode)){
            seenRows.add(row.id);if(row.quoted)quotedRows++;if(row.reacted)reactionRows++;
            if(!row.asset.isEmpty()){
                mediaRows++;types.add(row.kind);
                if(decoded(m,loaded,row.asset)){readyMediaRows++;seenTextures.add(row.asset);}
            }
        }
    }

    public static JsonObject evidence(Minecraft m,String mode){
        var data=new JsonObject();data.addProperty("mode",mode);data.addProperty("startingVisibleRows",startRows);
        data.addProperty("maxRowsOnLoadedPage",maxPageRows);data.addProperty("wheelEvents",wheelEvents);
        data.addProperty("sampledSnapshots",samples);data.addProperty("differentVisibleRows",seenRows.size());
        data.addProperty("differentVisibleGpuTextures",seenTextures.size());data.addProperty("visibleMediaRowSamples",mediaRows);
        data.addProperty("decodedVisibleMediaRowSamples",readyMediaRows);data.addProperty("quotedRowSamples",quotedRows);
        data.addProperty("reactionRowSamples",reactionRows);data.add("attachmentTypes",new com.google.gson.Gson().toJsonTree(types));
        boolean rich=mode.equals("global_rich")||mode.equals("social_scroll");
        if(startRows<1||samples<4||wheelEvents<3||seenRows.size()<=startRows||seenTextures.size()<2||rich&&(quotedRows==0||reactionRows==0))
            throw new IllegalStateException("Unrepresentative workload "+data);
        return data;
    }
}
