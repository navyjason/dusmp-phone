package net.dusmp.phone;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.StringUtil;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.glfw.GLFW;

/** Compact composer. Pasted paragraphs retain their line breaks in the outgoing message. */
final class ParagraphField extends EditBox {
    private final int limit;
    private final Font font;
    private record Line(int start,int end){}
    private List<Line> lines=List.of();
    private String measured;
    private int measuredWidth,anchor,capacity,first;
    ParagraphField(Font font,int x,int y,int width,int height,Component label,int limit){
        super(font,x,y,width,height,label);
        this.limit=limit;this.font=font;setTextShadow(false);
        setMaxLength(limit);
        setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Shift+Enter for a line break")));
        setFormatter((value,offset)->FormattedCharSequence.forward(value.replace('\n',' '),Style.EMPTY));
    }
    void wrap(int maxLines){capacity=maxLines;}
    int rows(){
        if(capacity==0)return 1;
        String text=getValue();int width=Math.max(1,getWidth()-2);
        if(!text.equals(measured) || width!=measuredWidth){
            var result=new ArrayList<Line>();
            font.getSplitter().splitLines(text,width,Style.EMPTY,false,(style,start,end)->result.add(new Line(start,end)));
            if(text.isEmpty() || text.endsWith("\n"))result.add(new Line(text.length(),text.length()));
            measured=text;measuredWidth=width;lines=result;
        }
        return Math.min(capacity,lines.size());
    }
    int selection(){return anchor;}
    @Override public void setHighlightPos(int pos){super.setHighlightPos(pos);anchor=Math.clamp(pos,0,getValue().length());}
    private int cursorLine(){
        rows();
        int at=getCursorPosition();
        for(int i=lines.size()-1;i>=0;i--)if(at>=lines.get(i).start)return i;
        return 0;
    }
    private String part(Line l,int end){return getValue().substring(l.start,Math.clamp(end,l.start,l.end));}
    private int indexAt(Line l,int dx){
        return l.start+font.plainSubstrByWidth(part(l,l.end),Math.max(0,dx)).length();
    }
    private void follow(int row){first=Math.clamp(first,Math.max(0,row-rows()+1),Math.min(row,lines.size()-rows()));}
    private int point(double mx,double my){
        int row=cursorLine();follow(row);
        return indexAt(lines.get(Math.clamp(first+(int)Math.floor((my-getY())/font.lineHeight),0,lines.size()-1)),(int)(mx-getX()));
    }
    @Override public void onClick(double x,double y){
        if(capacity==0){super.onClick(x,y);return;}moveCursorTo(point(x,y),Screen.hasShiftDown());
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){
        if(capacity>0 && button==0 && isFocused()){moveCursorTo(point(x,y),true);return true;}
        return super.mouseDragged(x,y,button,dx,dy);
    }
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(capacity>0 && canConsumeInput() && !Screen.hasControlDown()){
            int current=cursorLine();var line=lines.get(current);
            if(key==GLFW.GLFW_KEY_UP || key==GLFW.GLFW_KEY_DOWN){
                int target=Math.clamp(current+(key==GLFW.GLFW_KEY_UP?-1:1),0,lines.size()-1);
                moveCursorTo(indexAt(lines.get(target),font.width(part(line,getCursorPosition()))+1),Screen.hasShiftDown());return true;
            }
            if(key==GLFW.GLFW_KEY_HOME || key==GLFW.GLFW_KEY_END){
                moveCursorTo(key==GLFW.GLFW_KEY_HOME?line.start:line.end,Screen.hasShiftDown());return true;
            }
        }
        return super.keyPressed(key,scan,mods);
    }
    @Override public void renderWidget(GuiGraphics g,int mx,int my,float dt){
        if(capacity==0){super.renderWidget(g,mx,my,dt);return;}
        int current=cursorLine();follow(current);
        int caret=getCursorPosition(),lo=Math.min(caret,anchor),hi=Math.max(caret,anchor),left=getX(),top=getY();
        g.enableScissor(left,top,left+getWidth(),top+getHeight());
        for(int i=first;i<first+rows();i++){
            var line=lines.get(i);int y=top+(i-first)*font.lineHeight;
            if(lo<line.end && hi>line.start){
                int from=left+font.width(part(line,lo)),to=left+font.width(part(line,hi));
                g.fill(from,y,to,y+font.lineHeight,DuOsTheme.accentSurface(DuOsTheme.SURFACE,80));
            }
            if(line.end>line.start)g.drawString(font,part(line,line.end),left,y,DuOsTheme.PAPER,false);
            if(i==current && isFocused() && (net.minecraft.Util.getMillis()/500)%2==0){
                int x=left+font.width(part(line,caret));g.fill(x,y,x+1,y+font.lineHeight,DuOsTheme.accent());
            }
        }
        if(getValue().isEmpty() && !isFocused())g.drawString(font,getMessage(),left,top,DuOsTheme.MUTED,false);
        g.disableScissor();
    }
    @Override public void insertText(String text){
        if(!text.contains("\n") && !text.contains("\r")){super.insertText(text);return;}
        String paste=StringUtil.filterText(text.replace("\r\n","\n").replace('\r','\n').replace('\t',' '),true);
        super.insertText(""); // Native selection replacement places the caret at the start of the replaced range.
        String original=getValue();
        int at=getCursorPosition(),count=Math.min(paste.length(),limit-original.length());
        if(count>0 && Character.isHighSurrogate(paste.charAt(count-1)))count--;
        setValue(original.substring(0,at)+paste.substring(0,count)+original.substring(at));
        moveCursorTo(at+count,false);
    }
}
