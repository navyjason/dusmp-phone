package net.dusmp.phone;

import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class PhoneConfirmation extends Screen implements PhoneWindow.Surface {
    private final Component detail;
    private final BooleanConsumer result;
    private int x,y,w,h;
    PhoneConfirmation(Component title,Component detail,BooleanConsumer result){
        super(title);this.detail=detail;this.result=result;
    }
    public void shiftPhone(int dx,int dy){x+=dx;y+=dy;}
    @Override protected void init(){
        w=CallBanner.phoneWidth(width,height);h=CallBanner.contentHeight(height);
        x=PhoneWindow.x(width,w);y=CallBanner.contentY(height);
        int half=(w-23)/2,top=y+50+font.wordWrapHeight(detail,w-20);
        addRenderableWidget(new DuOsButton(x+10,top,half,17,"Yes",DuOsButton.Style.DANGER,()->result.accept(true)));
        addRenderableWidget(new DuOsButton(x+13+half,top,w-23-half,17,"No",DuOsButton.Style.NORMAL,this::onClose));
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float delta){}
    @Override public void render(GuiGraphics g,int mx,int my,float delta){
        DuOsTheme.handset(g,x,y,w,h);
        DuOsTheme.title(g,x,y,w,title.getString(),AppTile.App.MESSAGES,false);
        g.drawWordWrap(font,detail,x+10,y+38,w-20,DuOsTheme.PAPER);
        super.render(g,mx,my,delta);
    }
    @Override public void onClose(){result.accept(false);}
    @Override public boolean isPauseScreen(){return false;}
}
