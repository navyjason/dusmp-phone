package net.dusmp.phone;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Canonical Unicode strings and atlas cells share the order of the bundled CLDR name table. */
final class StandardEmoji {
    static final List<String> QUICK=List.of("👍","❤️","😂","🎉","😮","🔥");
    private static final Map<String,String> QUICK_NAMES=Map.of("👍","Thumbs up","❤️","Heart","😂","Laugh","🎉","Celebrate","😮","Surprised","🔥","Fire");
    record Glyph(String unicode,String name,int index){
        boolean matches(String query){
            return query.isEmpty() || unicode.contains(query) || name.toLowerCase(Locale.ROOT).contains(query)
                || QUICK_NAMES.getOrDefault(unicode,"").toLowerCase(Locale.ROOT).contains(query);
        }
        String label(){return QUICK_NAMES.getOrDefault(unicode,name);}
        void draw(GuiGraphics g,int x,int y,int size){
            if(index<0){g.drawCenteredString(Handset.mc.font,unicode,x+size/2,y,0xffffffff);return;}
            int cell=index%256;
            g.blit(Catalog.SHEETS.get(index/256),x,y,size,size,(cell%16)*16f,(cell/16)*16f,16,16,256,256);
        }
    }
    private static final class Catalog {
        static final Map<String,Glyph> BY_CODE;
        static final List<Glyph> ALL;
        static final List<ResourceLocation> SHEETS;
        static {
            var map=new LinkedHashMap<String,Glyph>();
            try(var source=Handset.mc.getResourceManager().open(ResourceLocation.fromNamespaceAndPath(PhoneMod.ID,"emoji/standard.tsv"));
                var reader=new BufferedReader(new InputStreamReader(source,StandardCharsets.UTF_8))){
                String line;int index=0;
                while((line=reader.readLine())!=null){
                    int tab=line.indexOf('\t');
                    if(tab>0){String code=line.substring(0,tab);map.put(code,new Glyph(code,line.substring(tab+1),index));}
                    index++;
                }
            }catch(IOException unavailable){
                for(String code:QUICK)map.put(code,new Glyph(code,QUICK_NAMES.get(code),-1));
            }
            ALL=List.copyOf(map.values());BY_CODE=Map.copyOf(map);
            int end=ALL.isEmpty()?0:ALL.getLast().index+1;
            var sheets=new ArrayList<ResourceLocation>();
            for(int i=0;i*256<end;i++)sheets.add(ResourceLocation.fromNamespaceAndPath(PhoneMod.ID,"textures/gui/emoji/standard_"+i+".png"));
            SHEETS=List.copyOf(sheets);
        }
    }
    static List<Glyph> all(){return Catalog.ALL;}
    static Glyph get(String code){
        var glyph=Catalog.BY_CODE.get(code);
        return glyph==null?new Glyph(code,code,-1):glyph;
    }
}
