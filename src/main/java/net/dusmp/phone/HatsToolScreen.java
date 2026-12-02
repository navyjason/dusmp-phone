package net.dusmp.phone;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

abstract class HatsToolScreen extends Screen implements PhoneWindow.Surface {
    public void shiftPhone(int dx,int dy){x+=dx;y+=dy;}

    final Screen parent;
    int x,y,w,h,first;
    String status="";
    HatsToolScreen(Screen parent,String name){super(Component.literal(name));this.parent=parent;}
    @Override protected final void init(){
        h=CallBanner.contentHeight(height);w=CallBanner.phoneWidth(width,height);x=PhoneWindow.x(width,w);y=CallBanner.contentY(height);
        controls();
    }
    abstract void controls();
    abstract String heading();
    void contents(GuiGraphics g,int mx,int my){}
    void reset(){first=0;status="";rebuildWidgets();}
    void back(){minecraft.setScreen(parent);}
    @Override public final void onClose(){back();}
    void navigation(){
        button(7,8,18,16,"Back",DuOsButton.Style.BACK,this::back);
        button(w/2-12,h-16,24,12,"Home",DuOsButton.Style.HOME,this::home);
    }
    void home(){Handset.open("Home");}
    Button button(int left,int top,int width,int height,String label,DuOsButton.Style style,Runnable action){
        var b=new DuOsButton(x+left,y+top,width,height,label,style,action);
        if(font.width(label)>width-4)b.setTooltip(Tooltip.create(Component.literal(label)));
        return addRenderableWidget(b);
    }
    Button action(int left,int top,int width,String label,Runnable run){return button(left,top,width,17,label,DuOsButton.Style.NORMAL,run);}
    void pair(int top,String left,Runnable leftAction,String right,Runnable rightAction){
        int half=(w-22)/2;
        action(10,top,half,left,leftAction);
        action(12+half,top,w-22-half,right,rightAction);
    }
    EditBox input(int left,int top,int wide,String hint,String value){
        var field=addRenderableWidget(new EditBox(font,x+left,y+top,wide,17,Component.literal(hint)));
        field.setMaxLength(80);field.setValue(value);field.setHint(Component.literal(hint));return field;
    }
    <T> void list(List<T> values,int top,int end,Function<T,String> name,Consumer<T> choose){
        int size=Math.max(1,(end-top-19)/19);
        first=Math.min(first,Math.max(0,values.size()-1));
        for(int i=first;i<Math.min(values.size(),first+size);i++){
            T value=values.get(i);action(10,top+(i-first)*19,w-20,name.apply(value),()->choose.accept(value));
        }
        if(values.size()>size || first>0){
            int half=(w-22)/2;
            action(10,end-18,half,"Previous",()->{first=Math.max(0,first-size);rebuildWidgets();}).active=first>0;
            action(12+half,end-18,w-22-half,"Next",()->{first+=size;rebuildWidgets();}).active=first+size<values.size();
        }
    }
    void label(GuiGraphics g,int left,int top,String text,int color){
        g.drawString(font,font.plainSubstrByWidth(text,w-left-10),x+left,y+top,color,false);
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float delta){}
    @Override public void render(GuiGraphics g,int mx,int my,float delta){
        DuOsTheme.handset(g,x,y,w,h);
        DuOsTheme.title(g,x,y,w,heading(),AppTile.App.HATS,false);
        contents(g,mx,my);
        if(!status.isBlank())g.drawString(font,font.plainSubstrByWidth(status,w/2-24),x+10,y+h-15,0xffffdc9e,false);
        super.render(g,mx,my,delta);
    }
    @Override public boolean isPauseScreen(){return false;}
}

