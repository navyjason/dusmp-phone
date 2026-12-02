package net.dusmp.phone;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Pixel coordinates for the camera's recessed LCD and its physical controls. */
final class CameraChrome {
    static final int SHELL=0xff37444a, GRIP=0xff243036, METAL=0xff98a8a5, EDGE=0xff617174;
    static final int LCD=0xff101b20, LIT=0xff9ed5be, TEXT=0xffdce7da, DIM=0xffa4bbb3;
    record Box(int x,int y,int w,int h){
        Box shift(int dx,int dy){return new Box(x+dx,y+dy,w,h);}
        int right(){return x+w;}int bottom(){return y+h;}
        boolean contains(double mx,double my){return mx>=x && mx<right() && my>=y && my<bottom();}
    }
    static void surround(GuiGraphics g,Box outer,Box hole,int color){
        g.fill(outer.x,outer.y,outer.right(),hole.y,color);
        g.fill(outer.x,hole.bottom(),outer.right(),outer.bottom(),color);
        g.fill(outer.x,hole.y,hole.x,hole.bottom(),color);
        g.fill(hole.right(),hole.y,outer.right(),hole.bottom(),color);
    }
    static Button home(Box glass,Runnable home){
        return new Button(glass.x()-15,glass.y()+glass.h()/2-12,12,24,Component.literal("Home"),b->home.run(),s->s.get()){
            {setTooltip(net.minecraft.client.gui.components.Tooltip.create(getMessage()));}
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt){
                if(isHoveredOrFocused())g.renderOutline(getX(),getY(),getWidth(),getHeight(),DuOsTheme.accent());
            }
        };
    }
    static void frame(GuiGraphics g,Box body,Box lcd,boolean physical){
        if(!physical){
            surround(g,body,lcd,DuOsTheme.INK);
            g.pose().pushPose();g.pose().translate(body.right(),body.y(),0);
            g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(90));
            DuOsTheme.handsetBezel(g,-5,-5,body.h()+10,body.w()+22);g.pose().popPose();
            DuOsTheme.statusBar(g,body.x(),body.y(),body.w());
            g.renderOutline(lcd.x()-1,lcd.y()-1,lcd.w()+2,lcd.h()+2,DuOsTheme.LINE);
            return;
        }
        int x=body.x,y=body.y,w=body.w,h=body.h;
        surround(g,new Box(x+3,y+4,w,h),lcd,0x99050910);
        surround(g,new Box(x+2,y,w-4,h),lcd,METAL);
        surround(g,new Box(x,y+3,w,h-6),lcd,EDGE);
        surround(g,new Box(x+3,y+3,w-6,h-6),lcd,SHELL);
        int gx=lcd.right()+8;
        g.fill(gx,y+11,x+w-5,y+h-9,GRIP);
        for(int i=y+25;i<y+h-12;i+=5)g.fill(x+w-11,i,x+w-7,i+2,SHELL);
        g.fill(x+22,y-3,x+42,y,EDGE);g.fill(x+24,y-5,x+40,y-3,METAL);
        g.fill(x+w-47,y-3,x+w-20,y,0xff615b53);g.fill(x+w-44,y-4,x+w-23,y-2,0xffd59a68);
        for(int i=0;i<5;i++)g.fill(x+13+i*3,y+9,x+14+i*3,y+12,0xff132025);
        g.fill(gx+4,y+12,gx+7,y+15,LIT);
        g.renderOutline(lcd.x-3,lcd.y-3,lcd.w+6,lcd.h+6,EDGE);
        g.renderOutline(lcd.x-2,lcd.y-2,lcd.w+4,lcd.h+4,0xff0a1216);
        g.renderOutline(lcd.x-1,lcd.y-1,lcd.w+2,lcd.h+2,0xff0a1216);
    }
    static void brackets(GuiGraphics g,Box rect,int len,int color){
        int x=rect.x,y=rect.y,r=rect.right(),b=rect.bottom();
        g.fill(x,y,x+len,y+1,color);g.fill(x,y,x+1,y+len,color);
        g.fill(r-len,y,r,y+1,color);g.fill(r-1,y,r,y+len,color);
        g.fill(x,b-1,x+len,b,color);g.fill(x,b-len,x+1,b,color);
        g.fill(r-len,b-1,r,b,color);g.fill(r-1,b-len,r,b,color);
    }
    static Button control(int x,int y,int w,int h,String label,boolean primary,Runnable action){
        return new Button(x,y,w,h,Component.literal(label),button->action.run(),text->text.get()){
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt){
                int left=getX(),top=getY(),width=getWidth(),height=getHeight();
                boolean hot=isHoveredOrFocused();
                DuOsTheme.cut(g,left,top,width,height,2,hot?TEXT:0xff788786);
                DuOsTheme.cut(g,left+1,top+1,width-2,height-3,1,primary?0xff794d40:GRIP);
                g.fill(left+3,top+height-2,left+width-3,top+height-1,0xff0b1417);
                var font=Handset.mc.font;
                String caption=getMessage().getString();
                if(caption.equals("Crop sticker") && font.width(caption)>width-5)caption="Crop";
                String text=font.plainSubstrByWidth(caption,width-5);
                g.drawString(font,text,left+(width-font.width(text))/2,top+(height-font.lineHeight)/2,active?TEXT:EDGE,false);
            }
        };
    }
}
