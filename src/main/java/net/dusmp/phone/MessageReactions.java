package net.dusmp.phone;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

final class MessageReactions {
    record Value(StandardEmoji.Glyph kind,int count,boolean mine){
        String number(){return count>999?"999+":Integer.toString(count);}
        String action(){return (mine?"Remove ":"Add ")+kind.label()+" reaction";}
    }
    private static Value read(JsonObject r){
        return new Value(StandardEmoji.get(PhoneScreen.str(r,"emoji")),r.get("count").getAsInt(),r.get("mine").getAsBoolean());
    }
    static Map<String,Value> values(JsonObject row){
        var result=new LinkedHashMap<String,Value>();
        if(row.has("reactions"))for(var item:row.getAsJsonArray("reactions")){
            var v=read(item.getAsJsonObject());if(v.count>0)result.put(v.kind.unicode(),v);
        }
        return result;
    }
    static Value value(Map<String,Value> values,StandardEmoji.Glyph glyph){
        var v=values.get(glyph.unicode());
        return v==null?new Value(glyph,0,false):v;
    }

    private record Chip(Value value,int x,int width){}
    private final List<Chip> chips=new ArrayList<>(3);
    private final int overflow,overflowX,preferredWidth;
    MessageReactions(JsonObject row,int width){
        int total=0;
        var mine=new ArrayList<Value>(3);var others=new ArrayList<Value>(3);
        if(row.has("reactions"))for(var item:row.getAsJsonArray("reactions")){
            var r=item.getAsJsonObject();if(r.get("count").getAsInt()<=0)continue;
            var first=r.get("mine").getAsBoolean()?mine:others;
            if(first.size()<3)first.add(read(r));total++;
        }
        mine.addAll(others);
        int x=0;
        for(var v:mine){
            int chipWidth=16+Handset.mc.font.width(v.number());
            int remaining=total-chips.size()-1;
            int reserve=remaining==0?0:2+overflowWidth(remaining);
            if(chips.size()==3 || x+chipWidth+reserve>width)break;
            chips.add(new Chip(v,x,chipWidth));x+=chipWidth+2;
        }
        overflow=total-chips.size();overflowX=x;
        preferredWidth=overflow>0?Math.min(width,x+overflowWidth(overflow)):Math.max(0,x-2);
    }
    private static int overflowWidth(int count){return 6+Handset.mc.font.width("+"+count);}
    int height(){return preferredWidth>0?13:0;}
    int preferredWidth(){return preferredWidth;}
    Value at(double x,double y){
        if(y<0 || y>=12)return null;
        for(var chip:chips)if(x>=chip.x && x<chip.x+chip.width)return chip.value;
        return null;
    }
    boolean overflowAt(double x,double y){return overflow>0 && x>=overflowX && x<preferredWidth && y>=0 && y<12;}
    private static void background(GuiGraphics g,int x,int y,int w,int h,boolean phone,boolean over,boolean mine){
        int accent=phone?DuOsTheme.accent():ChatHudStyle.accent(),base=phone?DuOsTheme.SURFACE:0xff353332;
        int border=over?(phone?DuOsTheme.PAPER:ChatHudStyle.TEXT):mine?accent:phone?DuOsTheme.LINE:0xff615b56;
        DuOsTheme.cut(g,x,y,w,h,2,border);
        DuOsTheme.cut(g,x+1,y+1,w-2,h-2,1,mine?DuOsTheme.mix(base,accent,35):base);
    }
    private static void paint(GuiGraphics g,int x,int y,int w,int h,Value v,boolean phone,boolean over,int iconSize,boolean showCount){
        background(g,x,y,w,h,phone,over,v.mine);
        int countWidth=showCount && v.count>0?Handset.mc.font.width(v.number())+2:0;
        int ix=x+(w-iconSize-countWidth)/2;
        v.kind.draw(g,ix,y+(h-iconSize)/2,iconSize);
        if(countWidth>0)g.drawString(Handset.mc.font,v.number(),ix+iconSize+2,y+(h-8)/2,phone?DuOsTheme.PAPER:ChatHudStyle.TEXT,false);
    }
    void draw(GuiGraphics g,int x,int y,boolean phone,double mx,double my){
        var over=at(mx-x,my-y);
        for(var c:chips)paint(g,x+c.x,y,c.width,12,c.value,phone,c.value==over,10,true);
        if(overflow>0){
            int width=preferredWidth-overflowX;
            background(g,x+overflowX,y,width,12,phone,overflowAt(mx-x,my-y),false);
            g.drawCenteredString(Handset.mc.font,"+"+overflow,x+overflowX+width/2,y+2,phone?DuOsTheme.PAPER:ChatHudStyle.TEXT);
        }
    }
    static Button choice(Value v,int x,int y,int w,int h,boolean phone,Runnable press){
        Button b=new Button(x,y,w,h,Component.literal(v.action()),button->press.run(),label->label.get()){
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt){
                int size=Math.min(16,h-3);
                boolean showCount=getWidth()>=size+6+Handset.mc.font.width(v.number());
                paint(g,getX(),getY(),getWidth(),getHeight(),v,phone,isHoveredOrFocused(),size,showCount);
                if(v.count>0 && !showCount)g.fill(getRight()-4,getY()+2,getRight()-2,getY()+4,phone?DuOsTheme.MINT:ChatHudStyle.TEXT);
                if(isFocused())g.renderOutline(getX(),getY(),getWidth(),getHeight(),phone?DuOsTheme.PAPER:ChatHudStyle.TEXT);
            }
        };
        b.setTooltip(Tooltip.create(Component.literal(v.kind.name()+(v.count==0?"":" · "+v.count)+(v.mine?" · Yours":""))));
        return b;
    }
}
