package net.dusmp.phone;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

final class DuOsButton extends Button {
    enum Style { NORMAL, PRIMARY, BACK, HOME, QUIET, DANGER, ICON, FOOTER }
    private final Style style;
    private final int icon;
    DuOsButton(int x,int y,int width,int height,String label,Style style,Runnable action){
        super(x,y,width,height,Component.literal(style==Style.BACK?"Back":label),button->action.run(),DEFAULT_NARRATION);
        this.style=style;
        this.icon=DuOsTheme.actionIcon(label);
        if(style==Style.ICON)setTooltip(Tooltip.create(getMessage()));
        if(style==Style.BACK)setTooltip(Tooltip.create(Component.literal("Back")));
        if(style==Style.HOME)setTooltip(Tooltip.create(Component.literal("Home")));
    }
    @Override protected void renderWidget(GuiGraphics g,int mx,int my,float delta){
        int x=getX(),y=getY(),w=getWidth(),h=getHeight();
        boolean focus=isHoveredOrFocused();
        if(style==Style.HOME){
            DuOsTheme.homeKey(g,x,y,focus);
            return;
        }
        if(style==Style.FOOTER){
            int accent=DuOsTheme.accent();
            int fill=DuOsTheme.mix(accent,focus?0xffffffff:DuOsTheme.primary(),focus?40:18);
            int edge=DuOsTheme.mix(accent,0xff302a30,60);
            DuOsTheme.cut(g,x,y,w,h,3,edge);DuOsTheme.cut(g,x+1,y+1,w-2,h-3,2,fill);
            g.fill(x+4,y+2,x+w-4,y+3,DuOsTheme.mix(fill,0xffffffff,45));
            var font=Handset.mc.font;
            int iconSize=14;
            var caption=font.plainSubstrByWidth(getMessage().getString(),w-26);
            int left=x+(w-font.width(caption)-(icon>=0?iconSize+4:0))/2;
            if(icon>=0)DuOsTheme.actionIcon(g,icon,left,y+(h-iconSize)/2,iconSize);
            int captionColor=DuOsTheme.brightInkOn(fill)?0xfffcfbfa:0xff26242a;
            g.drawString(font,caption,left+(icon>=0?iconSize+4:0),y+(h-font.lineHeight)/2,captionColor,false);
            return;
        }
        int fill=switch(style){case PRIMARY->DuOsTheme.accentSurface(DuOsTheme.INK,26);case DANGER->0xfff6d5d4;case BACK,QUIET->DuOsTheme.SURFACE;default->DuOsTheme.RAISED;};
        int edge=switch(style){case PRIMARY->DuOsTheme.mix(DuOsTheme.INK,DuOsTheme.accent(),54);case DANGER->0xff91616a;case BACK,QUIET->DuOsTheme.SURFACE;default->DuOsTheme.LINE;};
        DuOsTheme.cut(g,x,y,w,h,1,focus&&active?DuOsTheme.MINT:edge);
        DuOsTheme.cut(g,x+1,y+1,w-2,h-2,1,!active?DuOsTheme.SURFACE:focus?DuOsTheme.accentSurface(fill,17):fill);
        if(style==Style.ICON && icon>=0){
            int size=Math.min(14,Math.min(w,h)-4);
            DuOsTheme.actionIcon(g,icon,x+(w-size)/2,y+(h-size)/2,size);
        }else if(style==Style.BACK){
            int a=x+w/2-3,b=y+h/2;
            g.fill(a,b,a+7,b+1,DuOsTheme.PAPER);
            for(int i=1;i<=3;i++){g.fill(a+i,b-i,a+i+1,b-i+1,DuOsTheme.PAPER);g.fill(a+i,b+i,a+i+1,b+i+1,DuOsTheme.PAPER);}
        }else{
            var font=Handset.mc.font;
            String label=getMessage().getString();
            int glyph=(icon>=0 && w>=font.width(label)+18 && h>=13)?12:0;
            var text=font.plainSubstrByWidth(label,w-4-glyph);
            int start=x+(w-font.width(text)-glyph)/2;
            if(glyph>0)DuOsTheme.actionIcon(g,icon,start,y+(h-10)/2,10);
            int ink=!active?DuOsTheme.MUTED:style==Style.DANGER?0xff28272b:DuOsTheme.PAPER;
            g.drawString(font,text,start+glyph,y+(h-font.lineHeight)/2+1,ink,false);
        }
    }
}
