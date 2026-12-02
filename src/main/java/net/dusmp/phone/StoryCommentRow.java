package net.dusmp.phone;

import com.google.gson.JsonObject;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Fully wrapped comments share the Stories timeline and its scroll viewport. */
final class StoryCommentRow extends AbstractButton implements PhoneViewport.Clipped {
    private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());
    private final String person,name,when;
    private final List<FormattedCharSequence> lines;
    private final boolean mine;
    private final Runnable select;
    private int clipTop,clipBottom;

    StoryCommentRow(int width,int height,JsonObject row,List<FormattedCharSequence> lines,Runnable select){
        super(0,0,width,height,Component.literal(PhoneScreen.str(row,"name")+" · "+PhoneScreen.str(row,"text")));
        this.person=PhoneScreen.str(row,"person");this.name=PhoneScreen.str(row,"name");this.lines=lines;this.select=select;
        mine=row.get("mine").getAsBoolean();when=TIME.format(Instant.ofEpochMilli(row.get("created").getAsLong()));
        if(mine)setTooltip(Tooltip.create(Component.literal("Manage your comment")));
    }
    @Override public void clipRows(int top,int bottom){clipTop=top;clipBottom=bottom;}
    @Override public boolean isMouseOver(double x,double y){return y>=clipTop && y<clipBottom && super.isMouseOver(x,y);}
    @Override protected boolean clicked(double x,double y){return y>=clipTop && y<clipBottom && super.clicked(x,y);}
    @Override public void onPress(){if(mine)select.run();}
    @Override protected void updateWidgetNarration(NarrationElementOutput output){defaultButtonNarrationText(output);}
    @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt){
        int x=getX(),y=getY(),w=getWidth();var font=Handset.mc.font;
        DuOsTheme.cut(g,x,y,w,getHeight(),2,isHoveredOrFocused() && mine?DuOsTheme.RAISED:DuOsTheme.SURFACE);
        PhoneHeads.draw(g,person,name,x+4,y+3,11);
        int right=x+w-4;
        if(mine){g.drawString(font,"⋯",right-font.width("⋯"),y+4,DuOsTheme.MINT,false);right-=font.width("⋯")+3;}
        if(w>=118){right-=font.width(when);g.drawString(font,when,right,y+4,DuOsTheme.MUTED,false);right-=3;}
        g.drawString(font,font.plainSubstrByWidth(name,Math.max(1,right-x-18)),x+18,y+4,DuOsTheme.MINT,false);
        int pos=y+18;for(var line:lines){g.drawString(font,line,x+5,pos,DuOsTheme.PAPER,false);pos+=font.lineHeight;}
    }
}
