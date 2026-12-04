package net.dusmp.phone;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** One device position, stored as a fraction of available screen space at any GUI scale. */
final class PhoneWindow {
    interface Surface {
        default boolean isHandsetWindow(){return true;}
        default boolean movable(){return true;}
        void shiftPhone(int dx,int dy);
    }

    private static double horizontal=.5,vertical=.5;
    private static Screen dragging;
    private static int grabX,grabY;
    private static boolean moved;

    static boolean handset(Screen screen){return screen instanceof Surface surface && surface.isHandsetWindow();}
    static void install(IEventBus bus){
        bus.addListener(EventPriority.HIGHEST,HandsetScale::layout);
        bus.addListener(EventPriority.LOW,PhoneWindow::press);
        bus.addListener(PhoneWindow::drag);
        bus.addListener(PhoneWindow::release);
        bus.addListener((ScreenEvent.Closing e)->{if(e.getScreen()==dragging)finish();});
    }
    static void loadPreferences(){
        if(!PhonePreferences.SPEC.isLoaded())return;
        if(dragging==null){
            double nx=PhonePreferences.WINDOW_X.get(),ny=PhonePreferences.WINDOW_Y.get();
            Screen screen=Handset.mc.screen;
            if(handset(screen) && ((Surface)screen).movable() && screen.width>0)shift(screen,nx,ny);
            else{horizontal=nx;vertical=ny;}
        }
        DuOsTheme.apply(PhoneTint.parse(PhonePreferences.PRIMARY.get(),PhoneTint.BANANA),
                PhoneTint.parse(PhonePreferences.ACCENT.get(),PhoneTint.GOLD));
    }
    private static int minPosition(int free,boolean vertical){
        return Math.min(free,vertical?26:12);
    }
    private static int travel(int free,boolean vertical){
        return Math.max(0,free-minPosition(free,vertical)-(vertical?3:12));
    }
    private static int position(int viewport,int body,double fraction,boolean vertical){
        int free=Math.max(0,viewport-body);
        return minPosition(free,vertical)+(int)Math.round(travel(free,vertical)*fraction);
    }
    private static double fraction(int target,int viewport,int body,double prior,boolean vertical){
        int free=Math.max(0,viewport-body),range=travel(free,vertical);
        return range==0?prior:Math.clamp((double)(target-minPosition(free,vertical))/range,0.0,1.0);
    }
    static int x(int viewport,int body){return position(viewport,body,horizontal,false);}
    static int y(int viewport,int body){return position(viewport,body,vertical,true);}
    static void center(Screen screen){
        if(!handset(screen) || !((Surface)screen).movable())return;
        shift(screen,.5,.5);
        save();
    }
    private static void shift(Screen screen,double nx,double ny){
        int w=CallBanner.phoneWidth(screen.width,screen.height),h=CallBanner.outerHeight(screen.height);
        int oldX=x(screen.width,w),oldY=y(screen.height,h);
        horizontal=nx;vertical=ny;
        int dx=x(screen.width,w)-oldX,dy=y(screen.height,h)-oldY;
        if(dx==0 && dy==0)return;
        ((Surface)screen).shiftPhone(dx,dy);
        for(var child:screen.children())if(child instanceof AbstractWidget widget)
            widget.setPosition(widget.getX()+dx,widget.getY()+dy);
    }
    private static void press(ScreenEvent.MouseButtonPressed.Pre event){
        Screen screen=event.getScreen();
        if(event.getButton()!=0 || !handset(screen) || !((Surface)screen).movable())return;
        int w=CallBanner.phoneWidth(screen.width,screen.height),h=CallBanner.outerHeight(screen.height);
        int left=x(screen.width,w),top=y(screen.height,h);
        double mx=event.getMouseX(),my=event.getMouseY();
        if(DuOsTheme.homeHit(mx,my,left,top,w,h)){
            event.setCanceled(true);Handset.open("Home");return;
        }
        int titleTop=top+CallBanner.inset();
        if(mx<left+3 || mx>=left+w-3 || my<top+5-Math.clamp(w/15,8,15)*2 || my>=titleTop+28)return;
        for(var child:screen.children())if(child instanceof AbstractWidget widget && widget.visible
                && mx>=widget.getX() && mx<widget.getRight() && my>=widget.getY() && my<widget.getBottom())return;
        dragging=screen;grabX=(int)Math.floor(mx)-left;grabY=(int)Math.floor(my)-top;moved=false;
        event.setCanceled(true);
    }
    private static void drag(ScreenEvent.MouseDragged.Pre event){
        Screen screen=event.getScreen();
        if(event.getMouseButton()!=0 || screen!=dragging)return;
        event.setCanceled(true);
        int w=CallBanner.phoneWidth(screen.width,screen.height),h=CallBanner.outerHeight(screen.height);
        double nx=fraction((int)Math.floor(event.getMouseX())-grabX,screen.width,w,horizontal,false);
        double ny=fraction((int)Math.floor(event.getMouseY())-grabY,screen.height,h,vertical,true);
        moved|=nx!=horizontal || ny!=vertical;
        shift(screen,nx,ny);
    }
    private static void release(ScreenEvent.MouseButtonReleased.Pre event){
        if(event.getButton()==0 && event.getScreen()==dragging){
            event.setCanceled(true);finish();
        }
    }
    private static void finish(){
        dragging=null;
        if(moved){save();moved=false;}
    }
    private static void save(){
        if(!PhonePreferences.SPEC.isLoaded())return;
        PhonePreferences.WINDOW_X.set(horizontal);PhonePreferences.WINDOW_Y.set(vertical);
        PhonePreferences.SPEC.save();
    }
}
