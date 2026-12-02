package net.dusmp.phone;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

final class GalleryTool extends Button {
    enum Surface { PHONE, CAMERA, CHAT }
    private final Surface surface;
    private final boolean selected,showLabel;
    GalleryTool(int x,int y,int w,String label,Surface surface,boolean selected,boolean showLabel,Runnable action){
        super(x,y,w,17,Component.literal(label),button->action.run(),DEFAULT_NARRATION);
        this.surface=surface;this.selected=selected;this.showLabel=showLabel;
        setTooltip(Tooltip.create(getMessage()));
    }
    @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt){
        int x=getX(),y=getY(),w=getWidth(),h=getHeight();
        int face=switch(surface){case PHONE->DuOsTheme.SURFACE;case CAMERA->CameraChrome.GRIP;case CHAT->0xff2b2926;};
        int edge=switch(surface){case PHONE->DuOsTheme.LINE;case CAMERA->CameraChrome.EDGE;case CHAT->ChatHudStyle.MUTED;};
        int accent=switch(surface){case PHONE->DuOsTheme.MINT;case CAMERA->CameraChrome.LIT;case CHAT->ChatHudStyle.accent();};
        int ink=active?(surface==Surface.CAMERA?CameraChrome.TEXT:surface==Surface.CHAT?ChatHudStyle.TEXT:DuOsTheme.PAPER):edge;
        DuOsTheme.cut(g,x,y,w,h,1,isHoveredOrFocused()?accent:edge);
        DuOsTheme.cut(g,x+1,y+1,w-2,h-2,1,face);
        var font=Handset.mc.font;String name=getMessage().getString();
        int start=showLabel?x+(w-font.width(name)-12)/2:x+(w-10)/2;
        int iconY=y+(h-10)/2;
        if(name.equals("Stickers"))ChatHudStyle.Icon.STICKER.draw(g,start+1,iconY+2,ink);
        else if(name.equals("Photos"))DuOsTheme.actionIcon(g,14,start,iconY,10);
        else if(name.equals("Player view"))g.drawCenteredString(font,"1×",x+w/2,iconY+1,ink);
        else if(name.equals("Zoom in") || name.equals("Zoom out")){
            g.renderOutline(start,iconY,8,8,ink);
            g.fill(start+7,iconY+7,start+9,iconY+9,ink);g.fill(start+9,iconY+9,start+11,iconY+11,ink);
            g.fill(start+2,iconY+3,start+6,iconY+4,ink);
            if(name.equals("Zoom in"))g.fill(start+3,iconY+2,start+4,iconY+6,ink);
        }
        else if(name.equals("Previous") || name.equals("Next") || name.contains("Newer") || name.contains("Older")){
            boolean previous=name.equals("Previous") || name.contains("Newer");
            for(int i=0;i<4;i++){int sx=start+(previous?2+i:7-i);g.fill(sx,y+8-i,sx+2,y+9-i,ink);g.fill(sx,y+8+i,sx+2,y+9+i,ink);}
        }else DuOsTheme.actionIcon(g,DuOsTheme.actionIcon(name),start,iconY,10);
        if(showLabel)g.drawString(font,name,start+13,y+5,ink,false);
        if(selected)g.fill(x+2,y+h-2,x+w-2,y+h,accent);
    }
}
