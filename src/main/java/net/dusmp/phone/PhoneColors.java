package net.dusmp.phone;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class PhoneColors extends Screen implements PhoneWindow.Surface {
    private final PhoneScreen parent;
    private boolean darkPage;
    private int x,y,w,h,top,step;
    PhoneColors(PhoneScreen parent){super(Component.literal("Appearance"));this.parent=parent;darkPage=selected(true).dark;}
    public void shiftPhone(int dx,int dy){x+=dx;y+=dy;}
    @Override protected void init(){
        w=CallBanner.phoneWidth(width,height);h=CallBanner.contentHeight(height);
        x=PhoneWindow.x(width,w);y=CallBanner.contentY(height);
        addRenderableWidget(new DuOsButton(x+7,y+8,17,17,"Back",DuOsButton.Style.BACK,this::onClose));
        top=33;step=Math.clamp((h-115)/4,14,27);
        addColors(true,top+14);addColors(false,top+31+2*step);
        int side=18,row=y+top+33+4*step,center=x+(w-side)/2;
        addRenderableWidget(new SettingTile(center-22,row,side,"Light colors",SettingTile.Icon.SUN,!darkPage,false,()->palette(false)));
        addRenderableWidget(new SettingTile(center,row,side,"Dark colors",SettingTile.Icon.MOON,darkPage,false,()->palette(true)));
        addRenderableWidget(new SettingTile(center+22,row,side,"Center phone",SettingTile.Icon.CENTER,false,false,()->PhoneWindow.center(this)));
    }
    private void palette(boolean dark){if(darkPage!=dark){darkPage=dark;rebuildWidgets();}}
    private void addColors(boolean primary,int start){
        int side=step-2,left=x+(w-5*step)/2;
        PhoneTint selected=selected(primary);
        int position=0;
        for(PhoneTint color:PhoneTint.values()){
            if(color.dark!=darkPage)continue;
            int column=position%5,row=position++/5;
            addRenderableWidget(new Swatch(left+column*step,y+start+row*step,side,side,primary,color,selected==color));
        }
    }
    private static PhoneTint selected(boolean primary){
        return PhoneTint.parse((primary?PhonePreferences.PRIMARY:PhonePreferences.ACCENT).get(),primary?PhoneTint.BANANA:PhoneTint.GOLD);
    }
    private class Swatch extends Button {
        private final PhoneTint tint;
        private final boolean checked;
        Swatch(int left,int upper,int width,int height,boolean primary,PhoneTint color,boolean selected){
            super(left,upper,width,height,Component.literal((primary?"Primary":"Accent")+" · "+color.label),
                    button->choose(primary,color),DEFAULT_NARRATION);
            tint=color;checked=selected;
            setTooltip(Tooltip.create(Component.literal(color.label+(selected?" · Selected":""))));
        }
        @Override public void renderWidget(GuiGraphics g,int mx,int my,float delta){
            int left=getX(),upper=getY(),w=getWidth(),h=getHeight();
            DuOsTheme.cut(g,left,upper,w,h,2,isHoveredOrFocused() || checked?DuOsTheme.PAPER:DuOsTheme.LINE);
            DuOsTheme.cut(g,left+2,upper+2,w-4,h-4,1,tint.rgb);
            if(checked)g.drawString(font,"✓",left+(w-font.width("✓"))/2,upper+(h-font.lineHeight)/2,tint.dark?0xfffcfbfa:0xff202227,false);
        }
    }
    private void choose(boolean primary,PhoneTint color){
        (primary?PhonePreferences.PRIMARY:PhonePreferences.ACCENT).set(color.name());
        DuOsTheme.apply(selected(true),selected(false));
        PhonePreferences.SPEC.save();rebuildWidgets();
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float delta){}
    @Override public void render(GuiGraphics g,int mx,int my,float delta){
        DuOsTheme.handset(g,x,y,w,h);
        DuOsTheme.title(g,x,y,w,"Appearance",AppTile.App.VOICE,false);
        g.drawString(font,"Primary · "+selected(true).label,x+10,y+top+1,DuOsTheme.PAPER,false);
        g.drawString(font,"Accent · "+selected(false).label,x+10,y+top+18+2*step,DuOsTheme.PAPER,false);
        super.render(g,mx,my,delta);
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void onClose(){minecraft.setScreen(parent);}
}
