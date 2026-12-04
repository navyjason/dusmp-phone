package net.dusmp.phone;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.client.event.ScreenEvent;

final class CallBanner {
    private static final int BAND=21;
    static final int STATUS_HEIGHT=13;
    static int inset(){return STATUS_HEIGHT+(Calls.active()?BAND:0);}
    static int outerHeight(int height){
        var window=Handset.mc.getWindow();
        return outerHeight(height,window.getHeight(),window.getGuiScale());
    }
    static int outerHeight(int guiHeight,int pixels,double guiScale){
        // Design against the same physical display at 4x, the handset viewport supplies at least 3x when it fits.
        int reference=Math.clamp((pixels+3)/4-48,192,360);
        int target=guiScale>4?Math.max(192,(int)Math.round(reference*4/guiScale)):reference;
        return Math.min(guiHeight-48,target);
    }
    static int contentHeight(int height){return outerHeight(height)-inset();}
    static int contentY(int height){return PhoneWindow.y(height,outerHeight(height))+inset();}
    static int phoneWidth(int width,int height){return Math.min(width-42,10+Math.round((outerHeight(height)-22)*16f/26f));}
    static boolean docked(Screen screen){
        return PhoneWindow.handset(screen);
    }
    static boolean shows(Screen screen){
        return Calls.active() && Handset.mc.player!=null;
    }
    static void stateChanged(boolean wasActive){
        var screen=Handset.mc.screen;
        if(wasActive==Calls.active() || screen==null || !docked(screen))return;
        EditBox old=screen.getFocused() instanceof EditBox box?box:null;
        String text=old==null?"":old.getValue();
        int cursor=old==null?0:old.getCursorPosition();
        screen.resize(Handset.mc,screen.width,screen.height);
        if(old!=null)screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
            .filter(box->box.getMessage().equals(old.getMessage())).findFirst().ifPresent(box->{
                box.setValue(text);box.setCursorPosition(Math.min(cursor,text.length()));screen.setFocused(box);
            });
    }
    private record Layout(int x,int y,int width,boolean dock,boolean nativeHeader,boolean ring,int heads){
        int right(){return x+width;}
        int height(){return dock || nativeHeader?16:ring?47:29;}
        int headX(){return dock || nativeHeader?right()-4-(ring?32:0)-heads*14:x+5;}
        int headY(){return y+(dock || nativeHeader?2:14);}
        int micX(){return dock || nativeHeader?x+3:right()-15;}
        int micY(){return y+2;}
        int actionsX(){return dock || nativeHeader?right()-33:x+3;}
        int actionsY(){return y+(dock || nativeHeader?1:31);}
        int actionWidth(){return dock || nativeHeader?15:(width-7)/2;}
    }
    private static Layout layout(int width,int height,boolean menu){
        var screen=Handset.mc.screen;
        boolean dock=menu && docked(screen),ring=Calls.ringing();
        int w,x,y;
        boolean nativeHeader=false;
        if(dock){
            if(screen instanceof CameraScreen camera && !camera.physical()){
                var glass=camera.landscapeGlass();x=glass.x();w=glass.w();y=glass.y()+STATUS_HEIGHT;
            }else{
                w=phoneWidth(width,height)-12;x=PhoneWindow.x(width,w+12)+6;
                y=PhoneWindow.y(height,outerHeight(height))+5+STATUS_HEIGHT;
            }
        }else if(menu && PhoneVoiceSettings.isOpen(screen) && PhoneVoiceSettings.headerWidth()>=54){
            x=PhoneVoiceSettings.headerLeft();w=PhoneVoiceSettings.headerWidth();y=10;nativeHeader=true;
        }else{
            w=Math.min(123,Math.max(98,width/3));x=width-w-4;y=4;
        }
        int capacity=dock || nativeHeader?Math.clamp((w-34-(ring?32:0))/14,0,4):(w-22)/14;
        return new Layout(x,y,w,dock,nativeHeader,ring,Math.min(capacity,Calls.members().size()));
    }
    private static final int GREEN=0xff2e7752, LIVE=0xff126d54, NOMINAL=0xff7b7f85;
    private static boolean muted(){return Voice.muted() || Voice.voiceDisabled();}
    static void draw(GuiGraphics g,boolean menu){
        if(!Calls.active() || !Calls.supported())return;
        var font=Handset.mc.font;var b=layout(g.guiWidth(),g.guiHeight(),menu);
        int x=b.x,y=b.y,w=b.width;
        g.pose().pushPose();g.pose().translate(0,0,420);
        DuOsTheme.cut(g,x,y,w,b.height(),2,DuOsTheme.LINE);
        DuOsTheme.cut(g,x+1,y+1,w-2,b.height()-2,1,DuOsTheme.SURFACE);
        boolean compact=b.dock || b.nativeHeader;
        if(!compact){
            g.fill(x+2,y+2,x+4,y+b.height()-2,DuOsTheme.accent());
            DuOsTheme.actionIcon(g,21+SocialControl.Icon.CALL.ordinal(),x+6,y+3,10);
        }
        String label=Calls.bannerTitle();
        int left=compact?x+16:x+19,end=compact?b.headX()-2:b.micX()-2;
        if(end>left)g.drawString(font,font.plainSubstrByWidth(label,end-left),left,y+(compact?4:3),DuOsTheme.PAPER,false);
        var local=Handset.mc.player.getUUID();
        boolean talking=CallActivity.speaking(local,true) && Calls.route().confirmed() && !muted();
        mic(g,b.micX(),b.micY(),muted(),talking);
        for(int i=0;i<b.heads;i++){
            var person=Calls.members().get(i);head(g,person,b.headX()+i*14,b.headY(),12);
        }
        int extra=Calls.members().size()-b.heads;
        if(!compact && extra>0)g.drawString(font,"+"+extra,b.right()-17,y+16,DuOsTheme.MUTED,false);
        if(b.ring){
            int ax=b.actionsX(),ay=b.actionsY(),aw=b.actionWidth();
            DuOsTheme.cut(g,ax,ay,aw,14,2,0xffd0eacb);
            DuOsTheme.cut(g,ax+aw+1,ay,aw,14,2,0xfff0cfcb);
            String yes=compact?"✓":Calls.answerKey(true)+" ✓",no=compact?"×":Calls.answerKey(false)+" ×";
            g.drawString(font,yes,ax+(aw-font.width(yes))/2,ay+3,0xff245b3a,false);
            g.drawString(font,no,ax+aw+1+(aw-font.width(no))/2,ay+3,0xff7b3936,false);
        }
        g.pose().popPose();
    }
    static void head(GuiGraphics g,Calls.Person person,int x,int y,int size){
        boolean speaking=Calls.speaking(person),pending=person.ringing(),online=person.joined() && person.routed() && person.online();
        boolean pulse=(System.nanoTime()/300_000_000L&1L)==0;
        int border=speaking?LIVE:pending?(pulse?0xffb16a18:0xffe6c27f):online?GREEN:NOMINAL;
        g.fill(x,y,x+size,y+size,border);
        PhoneHeads.draw(g,person.uuid().toString(),person.name(),x+1,y+1,size-2);
        if(!online && !speaking)g.fill(x+1,y+1,x+size-1,y+size-1,pending?0x70696b6c:0xb3838588);
        if(speaking){
            for(int i=0;i<3;i++)g.fill(x+size-7+i*2,y+size-2-(i==1?4:2),x+size-6+i*2,y+size,0xffceffdc);
        }else if(pending && pulse)g.fill(x+size-4,y,x+size,y+3,0xffffbf46);
    }
    private static void mic(GuiGraphics g,int x,int y,boolean muted,boolean speaking){
        int ink=muted?0xff8a373a:speaking?LIVE:DuOsTheme.PAPER;
        DuOsTheme.cut(g,x,y,12,12,2,muted?0xffffd6ce:speaking?0xffc7f5d6:DuOsTheme.RAISED);
        g.fill(x+5,y+2,x+8,y+7,ink);
        g.fill(x+3,y+5,x+4,y+8,ink);g.fill(x+9,y+5,x+10,y+8,ink);
        g.fill(x+4,y+8,x+9,y+9,ink);g.fill(x+6,y+9,x+7,y+11,ink);
        if(muted)for(int i=1;i<=9;i++)g.fill(x+i,y+i,x+i+2,y+i+1,0xffa93c44);
    }
    static void click(ScreenEvent.MouseButtonPressed.Pre event){
        var screen=event.getScreen();
        if(event.getButton()!=0 || !Calls.supported() || !shows(screen) || screen instanceof CameraScreen camera && camera.capturesPointer())return;
        var b=layout(screen.width,screen.height,true);int mx=(int)event.getMouseX(),my=(int)event.getMouseY();
        if(mx<b.x || mx>=b.right() || my<b.y || my>=b.y+b.height())return;
        event.setCanceled(true);
        if(b.ring && mx>=b.actionsX() && my>=b.actionsY() && my<b.actionsY()+14){
            Calls.act(mx<b.actionsX()+b.actionWidth()?"answer":"leave_call");return;
        }
        if(mx>=b.micX() && mx<b.micX()+12 && my>=b.micY() && my<b.micY()+12){
            Voice.toggleMic();return;
        }
        int head=(mx-b.headX())/14;
        if(mx>=b.headX() && my>=b.headY() && my<b.headY()+12 && head<b.heads)
            PhoneScreen.openParticipant(Calls.members().get(head));
        else Handset.open("Calls");
    }
}
