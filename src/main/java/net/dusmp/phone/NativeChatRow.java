package net.dusmp.phone;

import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

/** A slice of a delivered vanilla component. Wrapping retains the font, style and actions of each glyph. */
final class NativeChatRow extends AbstractWidget {
    private final List<FormattedCharSequence> lines;

    NativeChatRow(int x,int y,int width,Component message,List<FormattedCharSequence> lines){
        super(x,y,width,lines.size()*Handset.mc.font.lineHeight,message);
        this.lines=lines;
    }

    static Style at(Font font,FormattedCharSequence line,int dx){
        return dx<0 || dx>=font.width(line)?null:font.getSplitter().componentStyleAtWidth(line,dx);
    }
    Style styleAt(double mx,double my){
        if(!isMouseOver(mx,my))return null;
        var font=Handset.mc.font;
        return at(font,lines.get((int)(my-getY())/font.lineHeight),(int)Math.floor(mx-getX()-2));
    }
    @Override public boolean mouseClicked(double mx,double my,int button){
        var screen=Handset.mc.screen;
        return button==0 && screen!=null && screen.handleComponentClicked(styleAt(mx,my));
    }
    @Override protected void renderWidget(GuiGraphics g,int mx,int my,float delta){
        int top=getY();
        for(var line:lines){
            g.drawString(Handset.mc.font,line,getX()+2,top,ChatHudStyle.TEXT,false);
            top+=Handset.mc.font.lineHeight;
        }
    }
    @Override protected void updateWidgetNarration(NarrationElementOutput out){
        out.add(NarratedElementType.TITLE,getMessage());
    }
}
